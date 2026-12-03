package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pmode.PModeEventListener;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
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
    protected DynamicDiscoveryLookupHelper dynamicDiscoveryLookupHelper;
    protected PModeProvider pModeProvider;
    protected SignalService signalService;
    private final PartyToLookupKeyProvider partyToLookupKeyProvider;
    private final FinalRecipientLookupKeyProvider finalRecipientLookupKeyProvider;
    private final UserMessageServiceHelper userMessageServiceHelper;
    private final DynamicDiscoveryCertificateCleanupService certificateCleanupService;
    private final DomibusLocalCacheService domibusLocalCacheService;

    public DynamicDiscoveryLookupService(DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao,
                                         DynamicDiscoveryLookupHelper dynamicDiscoveryLookupHelper, PModeProvider pModeProvider,
                                         SignalService signalService, PartyToLookupKeyProvider partyToLookupKeyProvider,
                                         FinalRecipientLookupKeyProvider finalRecipientLookupKeyProvider,
                                         UserMessageServiceHelper userMessageServiceHelper,
                                         DynamicDiscoveryCertificateCleanupService certificateCleanupService,
                                         DomibusLocalCacheService domibusLocalCacheService) {
        this.dynamicDiscoveryLookupDao = dynamicDiscoveryLookupDao;
        this.dynamicDiscoveryLookupHelper = dynamicDiscoveryLookupHelper;
        this.pModeProvider = pModeProvider;
        this.signalService = signalService;
        this.partyToLookupKeyProvider = partyToLookupKeyProvider;
        this.finalRecipientLookupKeyProvider = finalRecipientLookupKeyProvider;
        this.userMessageServiceHelper = userMessageServiceHelper;
        this.certificateCleanupService = certificateCleanupService;
        this.domibusLocalCacheService = domibusLocalCacheService;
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
     * Persist the discovered URL for either source, in the lookup of its own lookup context.
     * Save the time when the DDC lookup was performed last time.
     * We use the discovered time as retention parameter to clean up using a job the dynamically discovered certificates and parties.
     * Only FINAL_RECIPIENT populates the URL cache, which holds the most recently discovered URL of each final
     * recipient. Sending does not read that cache: it reads the lookup of the message's own lookup context.
     */
    @Override
    public void afterDynamicDiscoveryLookup(String finalRecipientValue,
                                            String discoveredEndpointUrl,
                                            String partyName,
                                            String partyType,
                                            List<String> partyProcessNames,
                                            String certificateCn,
                                            X509Certificate x509Certificate,
                                            DynamicDiscoveryValueSource dynamicDiscoveryValueSource,
                                            String lookupKey,
                                            String lookupContext) {
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup() && finalRecipientValue == null) {
            LOG.debug("Final recipient value is null for party [{}] when using Dynamic Discovery Value Source [{}]. Skipping discovered URL [{}] caching in afterDynamicDiscoveryLookup", partyName, dynamicDiscoveryValueSource, discoveredEndpointUrl);
            return;
        }

        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipientValue, discoveredEndpointUrl, partyName, partyType, partyProcessNames, certificateCn, x509Certificate, dynamicDiscoveryValueSource, lookupKey, lookupContext);

        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            finalRecipientAccessPointUrls.put(finalRecipientValue, discoveredEndpointUrl);
        } else {
            LOG.debug("Persisted PARTY_TO URL for lookup key [{}]; final-recipient URL cache is unchanged", lookupKey);
        }

    }

    /**
     * Reads a keyed PARTY_TO URL in the current domain, returning null if absent. Replaces ambiguous
     * party-name lookup; legacy unkeyed rows are not guessed. Callers with a resolved receiver must
     * use the message-based overload, which additionally checks that the lookup's PARTY_NAME matches the resolved receiver's name.
     */
    public String getPartyToEndpointURL(String lookupKey) {
        final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey);
        if (lookup == null) {
            LOG.debug("No PARTY_TO endpoint URL found for lookup key [{}]", lookupKey);
            return null;
        }
        LOG.debug("Read PARTY_TO endpoint URL from database for lookup key [{}]", lookupKey);
        return lookup.getFinalRecipientUrl();
    }

    /**
     * Shares source-aware URL selection between discovery restoration and PUSH send/retry.
     * PARTY_TO uses the full request key and checks the receiver's party name; FINAL_RECIPIENT uses the lookup
     * of the message's own lookup context. A missing result stays null so callers can restore or reject;
     * this method neither consults SMP nor falls back to the PMode endpoint.
     */
    public String getEndpointURL(UserMessage userMessage, String receiverPartyName, DynamicDiscoveryValueSource source) {
        if (source != null && source.isPartyToLookup()) {
            LOG.debug("Resolving PARTY_TO endpoint for message [{}]", userMessage.getMessageId());
            return getPartyToEndpointURL(userMessage, receiverPartyName);
        }
        LOG.debug("Resolving FINAL_RECIPIENT endpoint for message [{}]", userMessage.getMessageId());
        return getFinalRecipientEndpointURL(userMessage);
    }

    /**
     * Reads the URL discovered for the message's own lookup context: its final recipient, document type and
     * process. One final recipient can publish a different URL for each document type, for example when its
     * invoices and its orders are hosted by different tenants of a shared access point, so the URL of another
     * document type is never used. When the context has no lookup, the final recipient's lookup without a key
     * is used: it was saved before one lookup was kept per document type and is the only URL known for
     * messages submitted then. Returns null when neither exists. Both are read from the database, so the
     * per-recipient URL cache, which holds one URL whatever the document type, is not consulted.
     */
    private String getFinalRecipientEndpointURL(UserMessage userMessage) {
        final String finalRecipientValue = userMessageServiceHelper.getFinalRecipientValue(userMessage);
        if (finalRecipientValue == null) {
            LOG.debug("Message [{}] has no final recipient, so it has no FINAL_RECIPIENT lookup", userMessage.getMessageId());
            return null;
        }
        final String lookupContext = finalRecipientLookupKeyProvider.getLookupContext(userMessage);
        final String lookupKey = finalRecipientLookupKeyProvider.getLookupKey(lookupContext);
        final DynamicDiscoveryLookupEntity lookupOfContext = dynamicDiscoveryLookupDao.findByFinalRecipientLookupKey(lookupKey);
        if (lookupOfContext != null) {
            LOG.debug("Using FINAL_RECIPIENT lookup [{}] for message [{}]", lookupContext, userMessage.getMessageId());
            return lookupOfContext.getFinalRecipientUrl();
        }
        LOG.debug("No FINAL_RECIPIENT lookup for context [{}]; checking the lookup without a key of final recipient [{}]", lookupContext, finalRecipientValue);
        final DynamicDiscoveryLookupEntity lookupWithoutKey = dynamicDiscoveryLookupDao.findFinalRecipientLookupWithoutKey(finalRecipientValue);
        if (lookupWithoutKey == null) {
            LOG.debug("No FINAL_RECIPIENT lookup without a key for final recipient [{}]", finalRecipientValue);
            return null;
        }
        LOG.debug("Using the FINAL_RECIPIENT lookup without a key of final recipient [{}] for message [{}]",
                finalRecipientValue, userMessage.getMessageId());
        return lookupWithoutKey.getFinalRecipientUrl();
    }

    /**
     * Computes the same PARTY_TO key as discovery and verifies the row's internal party name against
     * the resolved receiver. Returns null on absence/mismatch rather than routing through another
     * party's row or the party's most recently discovered endpoint.
     * For example, a message addressed to PartyId {@code red_gw} can use a lookup whose
     * PARTY_NAME is {@code dyn_disc_red_gw_7ae82bf55c923a4c}; the URL comes from that lookup,
     * while the receiver's PartyId remains {@code red_gw}.
     */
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

    /**
     * Reads the most recently discovered URL of the final recipient, from the URL cache or the database.
     * A final recipient can have one lookup per document type and process, so this is not the URL of a
     * particular message and sending does not use it; sending reads
     * {@link #getEndpointURL(UserMessage, String, DynamicDiscoveryValueSource)}.
     */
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
        certificateCleanupService.deleteFromTruststoreExpiredDdcCertificates(dateLimit);

        if (shouldStop != null && shouldStop.getAsBoolean()) {
            LOG.info("Delete DDC lookup entries not discovered in the last period needs to stop now.");
            return;
        }

        //clean expired DDC parties from the PMode
        // Query retention again: discovery can refresh a lookup while certificate cleanup is running.
        deleteFromPmodeExpiredDdcParties(dateLimit);

        if (shouldStop != null && shouldStop.getAsBoolean()) {
            LOG.info("Delete DDC lookup entries not discovered in the last period needs to stop now.");
            return;
        }

        // Clean expired PARTY_TO and FINAL_RECIPIENT lookups; only the latter have URL-cache entries.
        // A FINAL_RECIPIENT lookup that designates a static party is kept: sending relies on it.
        deleteExpiredDdcLookups(dateLimit);
    }

    /**
     * Removes dynamic parties whose lookups are all dated and older than the retention cutoff.
     * Preserves static parties in the loaded PMode and the local gateway. PARTY_NAME contains
     * internal party names, not PartyId values. A party absent from the loaded PMode may still
     * have a persisted dynamic-party record to remove.
     */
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

    /**
     * Deletes expired lookups for both sources and invalidates the FINAL_RECIPIENT URL cache where
     * applicable. A FINAL_RECIPIENT lookup that designates a static party is kept, because sending
     * relies on it to route that final recipient to the URL published in SMP.
     */
    public void deleteExpiredDdcLookups(Date dateLimit) {
        final List<String> staticPartyNames = getStaticPartyNames();
        final List<DynamicDiscoveryLookupEntity> dynamicDiscoveryLookupEntities = dynamicDiscoveryLookupHelper.deleteFromDatabaseExpiredDdcLookups(dateLimit, staticPartyNames);
        if (CollectionUtils.isEmpty(dynamicDiscoveryLookupEntities)) {
            LOG.debug("There are no expired DDC lookup entities to delete");
            return;
        }

        invalidateFinalRecipients(dynamicDiscoveryLookupEntities);
    }

    /**
     * Lists the internal names of the parties that the current PMode defines statically, as opposed
     * to the parties added by discovery. Their FINAL_RECIPIENT lookups are kept by the cleanup.
     * Returns an empty list when the domain has no PMode, because no party is defined then.
     */
    private List<String> getStaticPartyNames() {
        final List<String> staticPartyNames = new ArrayList<>();
        if (!pModeProvider.isConfigurationLoaded()) {
            LOG.debug("No PMode is available, so no lookup designates a static party");
            return staticPartyNames;
        }
        final List<Party> allParties = pModeProvider.findAllParties();
        for (Party party : allParties) {
            if (!party.isDynamic()) {
                staticPartyNames.add(party.getName());
            }
        }
        LOG.debug("Static parties of the current PMode: [{}]", staticPartyNames);
        return staticPartyNames;
    }

    /**
     * Completes manual dynamic-party removal in the caller's transaction, after certificate validation/cleanup.
     * Removes both lookup sources and clears endpoint metadata even when no lookup rows remain. Endpoint keys
     * cannot all be reconstructed from persisted FINAL_RECIPIENT rows, so the whole lookupInfo cache is cleared.
     * Normal PMode refresh and expiry cleanup retain their existing endpoint-cache behavior.
     */
    @Transactional
    public void deleteDdcLookupsByPartyNames(List<String> partyNames) {
        if (CollectionUtils.isEmpty(partyNames)) {
            LOG.debug("No manually removed dynamic parties; discovery caches remain unchanged");
            return;
        }
        final List<DynamicDiscoveryLookupEntity> lookups = dynamicDiscoveryLookupHelper.deleteFromDatabaseDdcLookupsByPartyNames(partyNames);
        invalidateFinalRecipients(lookups);
        domibusLocalCacheService.clearCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT);
        signalService.signalClearDynamicDiscoveryEndpointCache();
    }

    private void invalidateFinalRecipients(List<DynamicDiscoveryLookupEntity> lookups) {
        final List<String> finalRecipients = lookups.stream()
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

}
