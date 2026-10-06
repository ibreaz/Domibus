package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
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

/**
 * Selects and removes expired discovery certificates while protecting required party and local-key aliases.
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

    /** Reuses the existing domain, persistence and profile services without introducing a new transaction boundary. */
    public DynamicDiscoveryCertificateCleanupService(DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao,
                                                     MultiDomainCryptoService multiDomainCryptoService,
                                                     DomainContextProvider domainProvider,
                                                     PModeProvider pModeProvider,
                                                     SecurityProfileProvider securityProfileProvider,
                                                     SecurityProfileService securityProfileService,
                                                     DynamicPartyDao dynamicPartyDao,
                                                     DynamicPartyCertificateAliases dynamicPartyCertificateAliases) {
        this.dynamicDiscoveryLookupDao = dynamicDiscoveryLookupDao;
        this.multiDomainCryptoService = multiDomainCryptoService;
        this.domainProvider = domainProvider;
        this.pModeProvider = pModeProvider;
        this.securityProfileProvider = securityProfileProvider;
        this.securityProfileService = securityProfileService;
        this.dynamicPartyDao = dynamicPartyDao;
        this.dynamicPartyCertificateAliases = dynamicPartyCertificateAliases;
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
        final Set<String> aliasesToDelete = getExpiredDiscoveryCertificateAliases(expiredPartyNames, configurations, dateLimit);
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
     * Collects existing legacy and configured-profile aliases belonging to eligible expired dynamic
     * parties. Each profile requires a stored SIGN fingerprint matching an expired discovery record;
     * the caller must still subtract aliases protected by remaining configuration before deletion.
     */
    private Set<String> getExpiredDiscoveryCertificateAliases(List<String> expiredPartyNames,
                                                              List<SecurityProfileConfiguration> configurations, Date dateLimit) {
        final Map<String, StoreEntry> truststoreEntries = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (StoreEntry entry : multiDomainCryptoService.getTrustStoreEntries(domainProvider.getCurrentDomain())) {
            truststoreEntries.put(entry.getName(), entry);
        }
        final List<DynamicDiscoveryLookupEntity> expiredLookups = dynamicDiscoveryLookupDao.findFinalRecipientsNotDiscoveredInTheLastPeriod(dateLimit);
        final Set<String> aliasesToDelete = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String partyName : expiredPartyNames) {
            if (!canRemoveDynamicPartyCertificates(partyName)) {
                LOG.debug("Skipping certificate cleanup for party [{}]: dynamic ownership is not established or the party is protected", partyName);
                continue;
            }
            // Include legacy and configured profiles: the effective profile can come from a leg.
            // A matching discovery fingerprint is required for each profile's SIGN alias.
            addDiscoveredCertificateAliases(partyName, null, expiredLookups, truststoreEntries, aliasesToDelete);
            for (SecurityProfileConfiguration configuration : configurations) {
                addDiscoveredCertificateAliases(partyName, configuration, expiredLookups, truststoreEntries, aliasesToDelete);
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
            LOG.debug("Keeping certificates for static party [{}] referenced by expired discovery lookups", partyName);
            return false;
        }
        if (StringUtils.equalsIgnoreCase(partyName, pModeProvider.getGatewayParty().getName())) {
            LOG.debug("Keeping certificates for the local access point [{}]", partyName);
            return false;
        }
        if (party == null && dynamicPartyDao.findDynamicParty(partyName) == null) {
            LOG.info("Keeping certificates referenced by expired lookup for [{}]: no dynamic party remains to establish alias ownership", partyName);
            return false;
        }
        return true;
    }

    /**
     * Requires the SIGN certificate fingerprint to match the discovery record before selecting this
     * profile's existing aliases for deletion, including ENCRYPT where enabled. There is no separately persisted ENCRYPT
     * fingerprint check here; protected aliases are filtered by the caller before deletion.
     */
    private void addDiscoveredCertificateAliases(String partyName, SecurityProfileConfiguration configuration,
                                                List<DynamicDiscoveryLookupEntity> expiredLookups,
                                                Map<String, StoreEntry> truststoreEntries, Set<String> aliases) {
        final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN);
        final StoreEntry signatureEntry = truststoreEntries.get(signatureAlias);
        if (signatureEntry == null || !hasDiscoveredSigningCertificate(partyName, signatureEntry, expiredLookups)) {
            LOG.debug("Keeping aliases for party [{}] and SIGN alias [{}]: no stored signing certificate matches its expired discovery records", partyName, signatureAlias);
            return;
        }
        final Set<String> discoveredAliases = dynamicPartyCertificateAliases.getAliasesForProfile(partyName, configuration);
        discoveredAliases.retainAll(truststoreEntries.keySet());
        aliases.addAll(discoveredAliases);
    }

    /** Matches the current SIGN fingerprint to an expired record for the same internal party name, not merely the same CN. */
    private boolean hasDiscoveredSigningCertificate(String partyName, StoreEntry signatureEntry,
                                                    List<DynamicDiscoveryLookupEntity> expiredLookups) {
        for (DynamicDiscoveryLookupEntity lookup : expiredLookups) {
            if (StringUtils.equals(partyName, lookup.getPartyName())
                    && StringUtils.isNotBlank(lookup.getFingerprint())
                    && StringUtils.equals(lookup.getFingerprint(), signatureEntry.getFingerprints())) {
                return true;
            }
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
