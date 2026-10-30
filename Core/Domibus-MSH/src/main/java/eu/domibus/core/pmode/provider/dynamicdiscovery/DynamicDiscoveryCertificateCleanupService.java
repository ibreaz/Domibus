package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static eu.domibus.core.crypto.DefaultDomainCryptoServiceSpiImpl.DB_SYNC_LOCK_KEY;
import static eu.domibus.core.crypto.DefaultDomainCryptoServiceSpiImpl.JAVA_CHANGE_LOCK;

/**
 * Selects and removes discovery certificates during expiry and manual party deletion,
 * while protecting required party and local-key aliases.
 * Extracted from {@link DynamicDiscoveryLookupService} to separate certificate alias checks and
 * security-profile checks from lookup URL management. The lookup service still coordinates
 * cleanup in certificate, party and lookup order.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class DynamicDiscoveryCertificateCleanupService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryCertificateCleanupService.class);

    private final DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao;
    private final MultiDomainCryptoService multiDomainCryptoService;
    private final DomainContextProvider domainProvider;
    private final PModeProvider pModeProvider;
    private final SecurityProfileProvider securityProfileProvider;
    private final SecurityProfileService securityProfileService;
    private final DynamicPartyDao dynamicPartyDao;
    private final DynamicPartyCertificateAliases dynamicPartyCertificateAliases;
    private final DomibusTaskExecutor domainTaskExecutor;
    private final CertificateService certificateService;
    private final KeystorePersistenceService keystorePersistenceService;

    /** Reuses the existing domain, persistence, profile and crypto synchronization services. */
    public DynamicDiscoveryCertificateCleanupService(DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao,
                                                     MultiDomainCryptoService multiDomainCryptoService,
                                                     DomainContextProvider domainProvider,
                                                     PModeProvider pModeProvider,
                                                     SecurityProfileProvider securityProfileProvider,
                                                     SecurityProfileService securityProfileService,
                                                     DynamicPartyDao dynamicPartyDao,
                                                     DynamicPartyCertificateAliases dynamicPartyCertificateAliases,
                                                     DomibusTaskExecutor domainTaskExecutor,
                                                     CertificateService certificateService,
                                                     KeystorePersistenceService keystorePersistenceService) {
        this.dynamicDiscoveryLookupDao = dynamicDiscoveryLookupDao;
        this.multiDomainCryptoService = multiDomainCryptoService;
        this.domainProvider = domainProvider;
        this.pModeProvider = pModeProvider;
        this.securityProfileProvider = securityProfileProvider;
        this.securityProfileService = securityProfileService;
        this.dynamicPartyDao = dynamicPartyDao;
        this.dynamicPartyCertificateAliases = dynamicPartyCertificateAliases;
        this.domainTaskExecutor = domainTaskExecutor;
        this.certificateService = certificateService;
        this.keystorePersistenceService = keystorePersistenceService;
    }

    /**
     * Deletes certificate aliases only for parties whose lookups are all dated and expired, after
     * checking that the party is dynamic, the recorded SIGN fingerprint matches, and the aliases
     * are not required by retained parties or local keys.
     * Resolves profile/purpose aliases rather than treating certificate CNs as truststore keys.
     * Inventory and deletion are separate operations, not an atomic lock against concurrent discovery.
     */
    public void deleteFromTruststoreExpiredDdcCertificates(Date dateLimit) {
        final List<String> expiredPartyNames = dynamicDiscoveryLookupDao.findPartiesNotDiscoveredInTheLastPeriod(dateLimit);
        if (CollectionUtils.isEmpty(expiredPartyNames)) {
            LOG.debug("No parties have all discovery lookups older than [{}]; keeping their certificate aliases", dateLimit);
            return;
        }

        final List<SecurityProfileConfiguration> configurations = securityProfileProvider.getSecurityProfileConfigurations(domainProvider.getCurrentDomain());
        final Set<String> protectedAliases = dynamicPartyCertificateAliases.getProtectedAliases(expiredPartyNames, configurations);
        final Map<String, Set<String>> fingerprintsByPartyName =
                dynamicDiscoveryLookupDao.findExpiredCertificateFingerprints(expiredPartyNames, dateLimit);
        final Set<String> aliasesToDelete = getDiscoveryCertificateAliases(expiredPartyNames, configurations,
                fingerprintsByPartyName, getTruststoreEntriesByAlias());
        for (String protectedAlias : protectedAliases) {
            if (aliasesToDelete.remove(protectedAlias)) {
                LOG.info("Keeping expired DDC certificate alias [{}] because it is reserved by remaining configuration or a local key", protectedAlias);
            }
        }
        if (aliasesToDelete.isEmpty()) {
            LOG.debug("No expired DDC certificate aliases can be safely deleted");
            return;
        }

        LOG.info("Deleting expired DDC certificate aliases [{}] from the current domain truststore", aliasesToDelete);
        deleteCertificatesFromTruststore(new ArrayList<>(aliasesToDelete));
    }

    /**
     * Validates certificate removal for Parties Save in the current domain while the dynamic parties still exist.
     * Each legacy or security-profile SIGN alias must match a fingerprint recorded for the same internal party name.
     * A matching SIGN certificate also selects that profile's ENCRYPT alias; discovery records do not contain a
     * separate ENCRYPT fingerprint. Missing aliases do not block removal, and aliases required by retained parties
     * or local keys are excluded from the result. No party, PMode or truststore entry is changed here.
     *
     * @param partyNames internal names of dynamic parties omitted from the submitted party list
     * @return truststore alias to current certificate fingerprint, for rechecking before deletion
     * @throws PModeValidationException if an existing alias lacks the required discovery SIGN fingerprint match
     */
    public Map<String, String> getCertificateFingerprintsForDynamicPartyRemoval(List<String> partyNames) {
        final Map<String, String> certificateFingerprintsByAlias = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (partyNames.isEmpty()) {
            LOG.debug("No dynamic parties selected for manual certificate removal");
            return certificateFingerprintsByAlias;
        }
        final List<SecurityProfileConfiguration> configurations = securityProfileProvider.getSecurityProfileConfigurations(domainProvider.getCurrentDomain());
        final Map<String, StoreEntry> truststoreEntries = getTruststoreEntriesByAlias();
        final Map<String, Set<String>> fingerprintsByPartyName = dynamicDiscoveryLookupDao.findCertificateFingerprintsByPartyNames(partyNames);
        final Set<String> aliases = getDiscoveryCertificateAliases(partyNames, configurations,
                fingerprintsByPartyName, truststoreEntries);
        validateCertificateOwnershipForRemoval(partyNames, configurations, fingerprintsByPartyName, truststoreEntries, aliases);
        aliases.removeAll(dynamicPartyCertificateAliases.getProtectedAliases(partyNames, configurations));
        for (String alias : aliases) {
            certificateFingerprintsByAlias.put(alias, truststoreEntries.get(alias).getFingerprints());
        }
        return certificateFingerprintsByAlias;
    }

    /**
     * Collects certificate validation issues across legacy aliases and every configured security profile, so Parties
     * Save rejects the whole removal before changing any dynamic party or PMode. Certificate aliases are compared
     * with the previously selected aliases; absence of an alias in the truststore is not a validation issue.
     *
     * @throws PModeValidationException if any selected party has existing certificate aliases without matching SIGN evidence
     */
    private void validateCertificateOwnershipForRemoval(List<String> partyNames,
                                                         List<SecurityProfileConfiguration> configurations,
                                                         Map<String, Set<String>> fingerprintsByPartyName,
                                                         Map<String, StoreEntry> truststoreEntries,
                                                         Set<String> discoveredAliases) {
        final List<ValidationIssue> issues = new ArrayList<>();
        for (String partyName : partyNames) {
            addUnverifiedCertificateRemovalIssue(partyName, null, fingerprintsByPartyName, truststoreEntries, discoveredAliases, issues);
            for (SecurityProfileConfiguration configuration : configurations) {
                addUnverifiedCertificateRemovalIssue(partyName, configuration, fingerprintsByPartyName, truststoreEntries, discoveredAliases, issues);
            }
        }
        if (!issues.isEmpty()) {
            throw new PModeValidationException("Cannot delete dynamic parties with unverified certificates. No changes were saved.", issues);
        }
    }

    /**
     * Adds an actionable validation issue for one party and security profile when existing certificate aliases were
     * not selected by the SIGN fingerprint check. Distinguishes a missing discovery record, a missing SIGN certificate
     * and a changed SIGN certificate; it does not independently verify an ENCRYPT certificate.
     *
     * @param partyName internal dynamic-party name, not a PartyId or certificate CN
     * @param configuration security profile, or {@code null} for legacy certificate aliases
     * @param fingerprintsByPartyName SIGN fingerprints recorded by dynamic discovery
     * @param truststoreEntries current-domain truststore entries indexed by case-insensitive alias
     * @param discoveredAliases aliases already selected through matching discovery SIGN fingerprints
     * @param issues accumulated errors for the complete party-list save
     */
    private void addUnverifiedCertificateRemovalIssue(String partyName, SecurityProfileConfiguration configuration,
                                                       Map<String, Set<String>> fingerprintsByPartyName,
                                                       Map<String, StoreEntry> truststoreEntries,
                                                       Set<String> discoveredAliases, List<ValidationIssue> issues) {
        final Set<String> unverifiedAliases = dynamicPartyCertificateAliases.getAliasesForProfile(partyName, configuration);
        // Missing certificates must not block party removal; only aliases still in the truststore require verification.
        unverifiedAliases.retainAll(truststoreEntries.keySet());
        unverifiedAliases.removeAll(discoveredAliases);
        final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN);
        if (unverifiedAliases.isEmpty()) {
            LOG.debug("No certificate ownership issue for dynamic party [{}] and SIGN alias [{}]: associated truststore aliases are absent or verified",
                    partyName, signatureAlias);
            return;
        }
        final String reason = getUnverifiedCertificateRemovalReason(
                fingerprintsByPartyName.get(partyName), signatureAlias, truststoreEntries);
        issues.add(new ValidationIssue("Cannot delete dynamic party [" + partyName + "]: certificate aliases "
                + unverifiedAliases + " cannot be removed because " + reason
                + ". Review the truststore and dynamic-discovery records before retrying.", ValidationIssue.Level.ERROR));
    }

    /**
     * Explains why existing aliases cannot be removed after the SIGN fingerprint validation failed.
     * Missing discovery fingerprints take precedence over a missing SIGN certificate; ENCRYPT is not checked independently.
     */
    private String getUnverifiedCertificateRemovalReason(Set<String> recordedSignFingerprints, String signatureAlias,
                                                         Map<String, StoreEntry> truststoreEntries) {
        if (CollectionUtils.isEmpty(recordedSignFingerprints)) {
            return "there is no recorded dynamic-discovery SIGN fingerprint";
        }
        if (!truststoreEntries.containsKey(signatureAlias)) {
            return "SIGN certificate [" + signatureAlias + "] is missing";
        }
        return "SIGN certificate [" + signatureAlias + "] does not match any recorded dynamic-discovery SIGN fingerprint";
    }

    /**
     * Removes captured certificates after persisting the new PMode within the party-list transaction. Rechecks the new PMode,
     * persisted parties and local keys, and retains an entry if its certificate changed since selection.
     * The party-list transaction can roll back database changes if truststore persistence fails.
     * The file-backed truststore is not transactional: failures after a file write and concurrent
     * changes across nodes are not made atomic with the PMode/DB update.
     *
     * @param certificateFingerprintsByAlias aliases and fingerprints captured before party removal
     */
    public void deleteCertificatesForRemovedDynamicParties(Map<String, String> certificateFingerprintsByAlias) {
        if (certificateFingerprintsByAlias.isEmpty()) {
            LOG.debug("No discovered certificates eligible for manual party removal");
            return;
        }
        domainTaskExecutor.executeWithLock(() -> {
            deleteUnchangedCertificates(certificateFingerprintsByAlias);
            return null;
        }, DB_SYNC_LOCK_KEY, JAVA_CHANGE_LOCK);
    }

    /**
     * Rechecks and removes captured aliases under the existing crypto lock shared with certificate uploads.
     * The nested crypto removal uses the same Java monitor or joins the transaction holding the database lock.
     */
    private void deleteUnchangedCertificates(Map<String, String> certificateFingerprintsByAlias) {
        final List<String> aliasesToDelete = getUnchangedUnprotectedAliases(certificateFingerprintsByAlias);
        if (aliasesToDelete.isEmpty()) {
            LOG.debug("No certificates remain eligible after checking the updated PMode and truststore");
            return;
        }
        LOG.info("Deleting discovery certificate aliases [{}] for manually removed dynamic parties", aliasesToDelete);
        deleteCertificatesFromTruststore(aliasesToDelete);
    }

    /**
     * Rechecks the captured aliases after saving the party list. Retained parties and local keys take precedence;
     * an absent entry or a changed persisted fingerprint is skipped. This comparison detects changes since selection,
     * not independent discovery evidence for ENCRYPT. The caller holds the crypto mutation lock through the persisted
     * truststore read and deletion, so both operations see the same store version even before a peer's reload notification.
     *
     * @param certificateFingerprintsByAlias aliases and current fingerprints captured before party removal
     * @return unchanged aliases no longer required by the saved configuration or local keys
     */
    private List<String> getUnchangedUnprotectedAliases(Map<String, String> certificateFingerprintsByAlias) {
        // The PMode is already updated: exclude no parties from protection, so every retained party remains protected.
        final Set<String> protectedAliases = dynamicPartyCertificateAliases.getProtectedAliases(List.of());
        final Map<String, StoreEntry> currentEntries = getPersistedTruststoreEntriesByAlias();
        final List<String> aliasesToDelete = new ArrayList<>();
        for (Map.Entry<String, String> certificateFingerprint : certificateFingerprintsByAlias.entrySet()) {
            final String alias = certificateFingerprint.getKey();
            if (protectedAliases.contains(alias)) {
                LOG.info("Keeping certificate alias [{}] after party removal: required by remaining configuration or a local key", alias);
                continue;
            }
            final StoreEntry current = currentEntries.get(alias);
            if (current == null || !StringUtils.equals(certificateFingerprint.getValue(), current.getFingerprints())) {
                LOG.debug("Skipping certificate alias [{}] after party removal: entry is absent or its certificate changed", alias);
                continue;
            }
            aliasesToDelete.add(alias);
        }
        return aliasesToDelete;
    }

    private Map<String, StoreEntry> getTruststoreEntriesByAlias() {
        final List<StoreEntry> entries = multiDomainCryptoService.getTrustStoreEntries(domainProvider.getCurrentDomain());
        return getTruststoreEntriesByAlias(entries);
    }

    /**
     * Reads the current domain's persisted truststore under the caller's crypto mutation lock. Acquiring that lock
     * does not refresh Merlin's cached store after a peer update; reading persistence directly avoids reload callbacks.
     */
    private Map<String, StoreEntry> getPersistedTruststoreEntriesByAlias() {
        final KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
        final List<StoreEntry> entries = certificateService.getStoreEntries(persistenceInfo);
        return getTruststoreEntriesByAlias(entries);
    }

    /** Indexes cached or persisted entries using the same case-insensitive certificate-alias comparison. */
    private Map<String, StoreEntry> getTruststoreEntriesByAlias(List<StoreEntry> entries) {
        final Map<String, StoreEntry> truststoreEntries = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (StoreEntry entry : entries) {
            truststoreEntries.put(entry.getName(), entry);
        }
        return truststoreEntries;
    }

    /**
     * Selects existing legacy and security-profile aliases for dynamic parties whose SIGN certificate matches their
     * discovery records. All configured profiles are considered because a PMode leg can select a profile independently
     * of the party. Static parties and the local gateway are excluded before certificate selection; callers must still
     * exclude aliases required by retained parties and local keys before deletion.
     *
     * @return selected aliases with case-insensitive comparison
     */
    private Set<String> getDiscoveryCertificateAliases(List<String> partyNames,
                                                       List<SecurityProfileConfiguration> configurations,
                                                       Map<String, Set<String>> fingerprintsByPartyName,
                                                       Map<String, StoreEntry> truststoreEntries) {
        final Set<String> aliasesToDelete = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String partyName : partyNames) {
            if (!canRemoveDynamicPartyCertificates(partyName)) {
                LOG.debug("Skipping certificate cleanup for party [{}]: dynamic ownership is not established or the party is protected", partyName);
                continue;
            }
            // Include legacy and configured profiles: the effective profile can come from a leg.
            // A matching discovery fingerprint is required for each profile's SIGN alias.
            addDiscoveredCertificateAliases(partyName, null, fingerprintsByPartyName, truststoreEntries, aliasesToDelete);
            for (SecurityProfileConfiguration configuration : configurations) {
                addDiscoveredCertificateAliases(partyName, configuration, fingerprintsByPartyName, truststoreEntries, aliasesToDelete);
            }
        }
        return aliasesToDelete;
    }

    /**
     * Requires a dynamic party in the loaded PMode or database; excludes static parties and the local gateway.
     * A leftover lookup alone is insufficient evidence to delete certificates after the party disappears.
     */
    private boolean canRemoveDynamicPartyCertificates(String partyName) {
        final Party party = pModeProvider.getPartyByName(partyName);
        if (party != null && !party.isDynamic()) {
            LOG.debug("Keeping certificates for static party [{}] referenced by discovery lookups", partyName);
            return false;
        }
        if (StringUtils.equalsIgnoreCase(partyName, pModeProvider.getGatewayParty().getName())) {
            LOG.debug("Keeping certificates for the local access point [{}]", partyName);
            return false;
        }
        if (party == null && !dynamicPartyDao.existsDynamicParty(partyName)) {
            LOG.info("Keeping certificates referenced by discovery lookup for [{}]: no corresponding dynamic party remains", partyName);
            return false;
        }
        LOG.debug("Dynamic party [{}] exists and is not the local access point; certificate fingerprint verification can proceed", partyName);
        return true;
    }

    /**
     * Requires the SIGN certificate fingerprint to match the discovery record before selecting this
     * profile's existing aliases for deletion, including ENCRYPT where enabled. There is no separately persisted ENCRYPT
     * fingerprint check here; protected aliases are filtered by the caller before deletion.
     */
    private void addDiscoveredCertificateAliases(String partyName, SecurityProfileConfiguration configuration,
                                                Map<String, Set<String>> fingerprintsByPartyName,
                                                Map<String, StoreEntry> truststoreEntries, Set<String> aliases) {
        final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN);
        final StoreEntry signatureEntry = truststoreEntries.get(signatureAlias);
        if (signatureEntry == null || !hasDiscoveredSigningCertificate(partyName, signatureEntry, fingerprintsByPartyName)) {
            LOG.debug("Keeping aliases for party [{}] and SIGN alias [{}]: no stored signing certificate matches its discovery records", partyName, signatureAlias);
            return;
        }
        final Set<String> discoveredAliases = dynamicPartyCertificateAliases.getAliasesForProfile(partyName, configuration);
        discoveredAliases.retainAll(truststoreEntries.keySet());
        // Matching SIGN also selects this profile's ENCRYPT alias; its discovery fingerprint is not independently verified.
        aliases.addAll(discoveredAliases);
    }

    /** Matches the current SIGN fingerprint to a discovery record for the same internal party name, not merely the same CN. */
    private boolean hasDiscoveredSigningCertificate(String partyName, StoreEntry signatureEntry,
                                                    Map<String, Set<String>> fingerprintsByPartyName) {
        final Set<String> discoveredFingerprints = fingerprintsByPartyName.get(partyName);
        if (discoveredFingerprints != null && discoveredFingerprints.contains(signatureEntry.getFingerprints())) {
            LOG.debug("SIGN certificate alias [{}] matches a recorded discovery fingerprint for dynamic party [{}]",
                    signatureEntry.getName(), partyName);
            return true;
        }
        LOG.debug("Certificate alias [{}] has no matching discovery fingerprint for party [{}]", signatureEntry.getName(), partyName);
        return false;
    }

    /**
     * Removes the caller-validated concrete aliases in the current domain through the shared crypto
     * service. Does not interpret PartyId/CN or repeat party and certificate alias checks; selection is performed upstream.
     */
    private void deleteCertificatesFromTruststore(List<String> certificateAliases) {
        final Domain currentDomain = domainProvider.getCurrentDomain();
        multiDomainCryptoService.removeCertificatesFromTrustStore(currentDomain, certificateAliases);
    }

}
