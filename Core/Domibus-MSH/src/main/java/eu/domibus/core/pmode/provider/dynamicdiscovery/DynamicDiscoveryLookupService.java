package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeEventListener;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.parties.DynamicParty;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * @author Cosmin Baciu
 * @since 5.1.1
 */
@Service
public class DynamicDiscoveryLookupService implements PModeEventListener {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryLookupService.class);

    private static final String PMODE_EVENT_LISTENER_NAME = DynamicDiscoveryLookupService.class.getName();

    private final Map<String, String> finalRecipientAccessPointUrls = new ConcurrentHashMap<>();

    protected DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao;
    protected CertificateService certificateService;
    protected MultiDomainCryptoService multiDomainCryptoService;
    protected DomainContextProvider domainProvider;
    protected DynamicDiscoveryLookupHelper dynamicDiscoveryLookupHelper;
    protected PModeProvider pModeProvider;
    protected SignalService signalService;
    protected SecurityProfileProvider securityProfileProvider;
    protected SecurityProfileService securityProfileService;
    protected DynamicPartyDao dynamicPartyDao;
    private final PartyToLookupKeyProvider partyToLookupKeyProvider;
    private final UserMessageServiceHelper userMessageServiceHelper;

    public DynamicDiscoveryLookupService(DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao, CertificateService certificateService,
                                         MultiDomainCryptoService multiDomainCryptoService, DomainContextProvider domainProvider,
                                         DynamicDiscoveryLookupHelper dynamicDiscoveryLookupHelper, PModeProvider pModeProvider,
                                         SignalService signalService, SecurityProfileProvider securityProfileProvider,
                                         SecurityProfileService securityProfileService, DynamicPartyDao dynamicPartyDao,
                                         PartyToLookupKeyProvider partyToLookupKeyProvider,
                                         UserMessageServiceHelper userMessageServiceHelper) {
        this.dynamicDiscoveryLookupDao = dynamicDiscoveryLookupDao;
        this.certificateService = certificateService;
        this.multiDomainCryptoService = multiDomainCryptoService;
        this.domainProvider = domainProvider;
        this.dynamicDiscoveryLookupHelper = dynamicDiscoveryLookupHelper;
        this.pModeProvider = pModeProvider;
        this.signalService = signalService;
        this.securityProfileProvider = securityProfileProvider;
        this.securityProfileService = securityProfileService;
        this.dynamicPartyDao = dynamicPartyDao;
        this.partyToLookupKeyProvider = partyToLookupKeyProvider;
        this.userMessageServiceHelper = userMessageServiceHelper;
    }

    @Override
    public String getName() {
        return PMODE_EVENT_LISTENER_NAME;
    }

    @Override
    public void onRefreshPMode() {
        LOG.info("Clearing the final recipient cache");

        //TODO do we need to clear this cache on PMode refresh?
        clearFinalRecipientAccessPointUrlsCache();
    }

    /**
     * Persist the discovered URL for either source. Only FINAL_RECIPIENT populates its URL cache.
     * Save the time when the DDC lookup was performed last time.
     * We use the discovered time as retention parameter to clean up using a job the dynamically discovered certificates and parties.
     */
    @Override
    public void afterDynamicDiscoveryLookup(String finalRecipientValue,
                                            String finalRecipientUrl,
                                            String partyName,
                                            String partyType,
                                            List<String> partyProcessNames,
                                            String certificateCn,
                                            X509Certificate x509Certificate,
                                            DynamicDiscoveryValueSource dynamicDiscoveryValueSource,
                                            String lookupKey) {
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup() && finalRecipientValue == null) {
            LOG.debug("Final recipient value is null for party [{}] when using Dynamic Discovery Value Source [{}]. Skipping final recipient URL [{}] caching in afterDynamicDiscoveryLookup", partyName, dynamicDiscoveryValueSource, finalRecipientUrl);
            return;
        }

        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipientValue, finalRecipientUrl, partyName, partyType, partyProcessNames, certificateCn, x509Certificate, dynamicDiscoveryValueSource, lookupKey);

        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            finalRecipientAccessPointUrls.put(finalRecipientValue, finalRecipientUrl);
        } else {
            LOG.debug("Persisted PARTY_TO URL for lookup key [{}]; final-recipient URL cache is unchanged", lookupKey);
        }

    }

    /** Reads only keyed PARTY_TO rows in the current domain, without a party-name fallback. */
    public String getPartyToEndpointURL(String lookupKey) {
        final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey);
        if (lookup == null) {
            LOG.debug("No PARTY_TO endpoint URL found for lookup key [{}]", lookupKey);
            return null;
        }
        LOG.debug("Read PARTY_TO endpoint URL from database for lookup key [{}]", lookupKey);
        return lookup.getFinalRecipientUrl();
    }

    /** Shared source-aware URL read for discovery restoration and PUSH send/retry. */
    public String getEndpointURL(UserMessage userMessage, String receiverPartyName, DynamicDiscoveryValueSource source) {
        if (source != null && source.isPartyToLookup()) {
            LOG.debug("Resolving PARTY_TO endpoint for message [{}]", userMessage.getMessageId());
            return getPartyToEndpointURL(userMessage, receiverPartyName);
        }
        LOG.debug("Resolving FINAL_RECIPIENT endpoint for message [{}]", userMessage.getMessageId());
        return getEndpointURL(userMessageServiceHelper.getFinalRecipientValue(userMessage));
    }

    /** Resolve the complete request key and verify that its lookup still belongs to the selected party. */
    private String getPartyToEndpointURL(UserMessage userMessage, String receiverPartyName) {
        final String lookupKey = partyToLookupKeyProvider.getLookupKey(userMessage);
        final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey);
        if (lookup == null || !StringUtils.equals(receiverPartyName, lookup.getPartyName())) {
            LOG.debug("No PARTY_TO lookup for key [{}] bound to receiver [{}]", lookupKey, receiverPartyName);
            return null;
        }
        LOG.debug("Using PARTY_TO lookup [{}] for receiver [{}] and message [{}]", lookupKey, receiverPartyName, userMessage.getMessageId());
        return lookup.getFinalRecipientUrl();
    }

    public String getEndpointURL(String finalRecipient) {
        if (finalRecipient == null) {
            LOG.debug("No final recipient provided");
            return null;
        }
        String finalRecipientAPUrl = finalRecipientAccessPointUrls.get(finalRecipient);

        if (StringUtils.isNotBlank(finalRecipientAPUrl)) {
            LOG.debug("Getting from cache the endpoint URL for final recipient [{}]", finalRecipient);
            return finalRecipientAPUrl;
        }
        LOG.debug("Checking from database the endpoint URL for final recipient [{}]", finalRecipient);
        final DynamicDiscoveryLookupEntity lookupEntity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
        if (lookupEntity == null) {
            LOG.debug("No endpoint URL found in the database for final recipient [{}]", finalRecipient);
            return null;
        }
        finalRecipientAPUrl = lookupEntity.getFinalRecipientUrl();
        LOG.debug("Updating the cache from database for final recipient [{}] with endpoint URL [{}]", finalRecipient, finalRecipientAPUrl);
        finalRecipientAccessPointUrls.put(finalRecipient, finalRecipientAPUrl);
        return finalRecipientAPUrl;
    }

    public void clearFinalRecipientAccessPointUrlsCache() {
        finalRecipientAccessPointUrls.clear();
    }

    public Map<String, String> getFinalRecipientAccessPointUrls() {
        return finalRecipientAccessPointUrls;
    }


    /**
     * Cleans the dynamically discovered entries which were not discovered more recently than the specified number of hours
     * It deletes the DCC entries from the truststore/PMode/database
     */
    public void deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(int retentionInHours, BooleanSupplier shouldStop) {
        Date dateLimit = DateUtils.addHours(new Date(), retentionInHours * -1);

        deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(dateLimit, shouldStop);
    }

    public void deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(Date dateLimit, BooleanSupplier shouldStop) {
        //clean expired DDC certificates from the truststore
        deleteFromTruststoreExpiredDdcCertificates(dateLimit);

        if (shouldStop != null && shouldStop.getAsBoolean()) {
            LOG.info("Delete DDC lookup entries not discovered in the last period needs to stop now.");
            return;
        }

        //clean expired DDC parties from the PMode
        deleteFromPmodeExpiredDdcParties(dateLimit);

        if (shouldStop != null && shouldStop.getAsBoolean()) {
            LOG.info("Delete DDC lookup entries not discovered in the last period needs to stop now.");
            return;
        }

        //clean expired DDC final recipients from the database and from the cache
        deleteExpiredDdcFinalRecipients(dateLimit);
    }

    protected void deleteFromTruststoreExpiredDdcCertificates(Date dateLimit) {
        final List<String> expiredPartyNames = dynamicDiscoveryLookupDao.findPartiesNotDiscoveredInTheLastPeriod(dateLimit);
        if (CollectionUtils.isEmpty(expiredPartyNames)) {
            LOG.debug("No parties have all discovery lookups older than [{}]; keeping their certificate aliases", dateLimit);
            return;
        }

        final List<SecurityProfileConfiguration> configurations = securityProfileProvider.getSecurityProfileConfigurations(domainProvider.getCurrentDomain());
        final Set<String> protectedAliases = getProtectedCertificateAliases(expiredPartyNames, configurations);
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

    private void addDiscoveredCertificateAliases(String partyName, SecurityProfileConfiguration configuration,
                                                List<DynamicDiscoveryLookupEntity> expiredLookups,
                                                Map<String, StoreEntry> truststoreEntries, Set<String> aliases) {
        final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN);
        final StoreEntry signatureEntry = truststoreEntries.get(signatureAlias);
        if (signatureEntry == null || !hasDiscoveredSigningCertificate(partyName, signatureEntry, expiredLookups)) {
            LOG.debug("Keeping aliases for party [{}] and SIGN alias [{}]: no stored signing certificate matches its expired discovery records", partyName, signatureAlias);
            return;
        }
        final Set<String> discoveredAliases = getPartyCertificateAliasesForProfile(partyName, configuration);
        discoveredAliases.retainAll(truststoreEntries.keySet());
        aliases.addAll(discoveredAliases);
    }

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

    protected void deleteFromPmodeExpiredDdcParties(Date dateLimit) {
        LOG.info("Getting the DDC parties which were not discovered more recently than [{}]", dateLimit);
        final List<String> partyNames = dynamicDiscoveryLookupDao.findPartiesNotDiscoveredInTheLastPeriod(dateLimit);
        final String accessPointPartyName = pModeProvider.getGatewayParty().getName();
        final List<String> partyNamesToDelete = new ArrayList<>();
        for (String partyName : partyNames) {
            if (StringUtils.equalsIgnoreCase(partyName, accessPointPartyName)) {
                LOG.info("Keeping expired DDC party [{}] because it is the access point party", partyName);
                continue;
            }

            final Party party = pModeProvider.getPartyByName(partyName);
            if (party == null) {
                LOG.debug("Expired DDC party [{}] is not present in the current PMode; deleting its persisted dynamic-party row", partyName);
                partyNamesToDelete.add(partyName);
                continue;
            }
            if (!party.isDynamic()) {
                LOG.info("Keeping expired DDC party [{}] because it is statically configured", partyName);
                continue;
            }
            partyNamesToDelete.add(partyName);
        }

        if (CollectionUtils.isEmpty(partyNamesToDelete)) {
            LOG.info("No expired DDC parties can be deleted because they are statically configured");
            return;
        }

        LOG.info("Deleting [{}] from PMode the DDC parties not discovered more recently than [{}] with the following party names: [{}]", partyNamesToDelete.size(), dateLimit, partyNamesToDelete);
        pModeProvider.removePartiesAndPersist(partyNamesToDelete);
    }

    protected Set<String> getProtectedCertificateAliases(List<String> expiredPartyNames, List<SecurityProfileConfiguration> configurations) {
        final Set<String> aliases = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        addRetainedPmodePartyCertificateAliases(expiredPartyNames, configurations, aliases);
        addRetainedPersistedPartyCertificateAliases(expiredPartyNames, configurations, aliases);
        addLocalKeyCertificateAliases(configurations, aliases);
        LOG.debug("Certificate aliases reserved by remaining parties and local keys: [{}]", aliases);
        return aliases;
    }

    private void addRetainedPmodePartyCertificateAliases(List<String> expiredPartyNames,
                                                        List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        for (Party party : pModeProvider.findAllParties()) {
            if (party.isDynamic() && expiredPartyNames.contains(party.getName())
                    && !StringUtils.equalsIgnoreCase(party.getName(), pModeProvider.getGatewayParty().getName())) {
                LOG.debug("Evaluating certificate aliases of expired dynamic party [{}] separately", party.getName());
                continue;
            }
            addPartyCertificateAliases(party.getName(), configurations, aliases);
        }
    }

    private void addRetainedPersistedPartyCertificateAliases(List<String> expiredPartyNames,
                                                            List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        // A dynamic party can temporarily be absent from this node's active PMode.
        for (DynamicParty party : dynamicPartyDao.findDynamicParties()) {
            if (expiredPartyNames.contains(party.getName())) {
                LOG.debug("Skipping alias protection for persisted expired dynamic party [{}]", party.getName());
                continue;
            }
            addPartyCertificateAliases(party.getName(), configurations, aliases);
        }
    }

    private void addLocalKeyCertificateAliases(List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        for (StoreEntry entry : multiDomainCryptoService.getKeyStoreEntries(domainProvider.getCurrentDomain())) {
            aliases.add(entry.getName());
            aliases.add(securityProfileService.cleanupHsmSuffix(entry.getName()));
        }
        for (SecurityProfileConfiguration configuration : configurations) {
            if (StringUtils.isNotBlank(configuration.getSignaturePrivateKeyAlias())) {
                aliases.add(configuration.getSignaturePrivateKeyAlias());
            }
            if (StringUtils.isNotBlank(configuration.getEncryptionPrivateKeyAlias())) {
                aliases.add(configuration.getEncryptionPrivateKeyAlias());
            }
        }
    }

    protected void addPartyCertificateAliases(String partyName, List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        // Preserve legacy aliases as well as aliases for the domain's configured profiles.
        aliases.addAll(getPartyCertificateAliasesForProfile(partyName, null));
        // The effective profile can come from the leg, not only from Party.securityProfile.
        for (SecurityProfileConfiguration configuration : configurations) {
            aliases.addAll(getPartyCertificateAliasesForProfile(partyName, configuration));
        }
    }

    private Set<String> getPartyCertificateAliasesForProfile(String partyName, SecurityProfileConfiguration configuration) {
        final Set<String> aliases = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        aliases.add(securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN));
        if (configuration == null || configuration.isLegacyConfiguration() || !configuration.isEncryptionEnabled()) {
            LOG.debug("No separate ENCRYPT alias required for party [{}] under this security configuration", partyName);
            return aliases;
        }
        aliases.add(securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.ENCRYPT));
        return aliases;
    }

    public void deleteExpiredDdcFinalRecipients(Date dateLimit) {
        final List<DynamicDiscoveryLookupEntity> dynamicDiscoveryLookupEntities = dynamicDiscoveryLookupHelper.deleteFromDatabaseExpiredDdcFinalRecipients(dateLimit);
        if (CollectionUtils.isEmpty(dynamicDiscoveryLookupEntities)) {
            LOG.debug("There are no expired DDC final recipients entities to delete");
            return;
        }

        final List<String> finalRecipients = dynamicDiscoveryLookupEntities.stream()
                .map(discoveryLookupEntity -> discoveryLookupEntity.getFinalRecipientValue())
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());

        //removing from the URL cache the final recipients value and signal to delete it also from the other members from the cluster
        deleteFinalRecipientsFromCache(finalRecipients);
        signalService.signalDeleteFinalRecipientCache(finalRecipients);
    }

    public void deleteFinalRecipientsFromCache(List<String> finalRecipients) {
        for (String finalRecipient : finalRecipients) {
            finalRecipientAccessPointUrls.remove(finalRecipient);
        }
    }

    protected void deleteCertificatesFromTruststore(List<String> certificateAliases) {
        final Domain currentDomain = domainProvider.getCurrentDomain();
        multiDomainCryptoService.removeCertificatesFromTrustStore(currentDomain, certificateAliases);
    }

}
