package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeEventListener;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.model.configuration.Party;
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

    public DynamicDiscoveryLookupService(DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao, CertificateService certificateService,
                                         MultiDomainCryptoService multiDomainCryptoService, DomainContextProvider domainProvider,
                                         DynamicDiscoveryLookupHelper dynamicDiscoveryLookupHelper, PModeProvider pModeProvider,
                                         SignalService signalService, SecurityProfileProvider securityProfileProvider,
                                         SecurityProfileService securityProfileService) {
        this.dynamicDiscoveryLookupDao = dynamicDiscoveryLookupDao;
        this.certificateService = certificateService;
        this.multiDomainCryptoService = multiDomainCryptoService;
        this.domainProvider = domainProvider;
        this.dynamicDiscoveryLookupHelper = dynamicDiscoveryLookupHelper;
        this.pModeProvider = pModeProvider;
        this.signalService = signalService;
        this.securityProfileProvider = securityProfileProvider;
        this.securityProfileService = securityProfileService;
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
        //DDC certificates
        LOG.info("Getting the DDC certificates which were not discovered more recently than [{}]", dateLimit);
        final List<String> certificateCNs = dynamicDiscoveryLookupDao.findCertificatesNotDiscoveredInTheLastPeriod(dateLimit);
        if (CollectionUtils.isEmpty(certificateCNs)) {
            LOG.info("No DDC certificates not discovered more recently than [{}] found", dateLimit);
            return;
        }

        // The current cleanup passes stored CNs directly to the store as aliases.
        final List<String> certificateCNsToDelete = getCertificateAliasesNotUsedByStaticParties(certificateCNs);
        if (CollectionUtils.isEmpty(certificateCNsToDelete)) {
            LOG.info("No expired DDC certificates can be deleted because they are used by static parties");
            return;
        }

        LOG.info("Deleting [{}] from truststore the DDC certificates not discovered more recently than [{}] with the following CNs: [{}]", certificateCNsToDelete.size(), dateLimit, certificateCNsToDelete);
        deleteCertificatesFromTruststore(certificateCNsToDelete);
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

    protected List<String> getCertificateAliasesNotUsedByStaticParties(List<String> certificateAliases) {
        final Set<String> staticPartyAliases = getStaticPartyCertificateAliases();
        final List<String> certificateAliasesToDelete = new ArrayList<>();
        for (String certificateAlias : certificateAliases) {
            if (staticPartyAliases.contains(certificateAlias)) {
                LOG.info("Keeping expired DDC certificate alias [{}] because it is reserved for a static party", certificateAlias);
                continue;
            }
            LOG.debug("Expired DDC certificate alias [{}] is not reserved for a static party and can be deleted", certificateAlias);
            certificateAliasesToDelete.add(certificateAlias);
        }
        LOG.debug("Found [{}] expired DDC certificate aliases which are not reserved for static parties: [{}]",
                certificateAliasesToDelete.size(), certificateAliasesToDelete);
        return certificateAliasesToDelete;
    }

    protected Set<String> getStaticPartyCertificateAliases() {
        final Set<String> aliases = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        final List<SecurityProfileConfiguration> configurations =
                securityProfileProvider.getSecurityProfileConfigurations(domainProvider.getCurrentDomain());
        for (Party party : pModeProvider.findAllParties()) {
            if (party.isDynamic()) {
                LOG.debug("Skipping dynamic party [{}] when collecting static certificate aliases", party.getName());
                continue;
            }

            addPartyCertificateAliases(party, configurations, aliases);
        }
        LOG.debug("Certificate aliases reserved for static parties: [{}]", aliases);
        return aliases;
    }

    protected void addPartyCertificateAliases(Party party, List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        // Preserve legacy aliases as well as aliases for the domain's configured profiles.
        aliases.add(securityProfileService.getCertificateAliasForPurpose(party.getName(), null, CertificatePurpose.SIGN));
        // The effective profile can come from the leg, not only from Party.securityProfile.
        for (SecurityProfileConfiguration configuration : configurations) {
            if (configuration.isSignatureEnabled()) {
                aliases.add(securityProfileService.getCertificateAliasForPurpose(party.getName(), configuration, CertificatePurpose.SIGN));
            }
            if (configuration.isEncryptionEnabled()) {
                aliases.add(securityProfileService.getCertificateAliasForPurpose(party.getName(), configuration, CertificatePurpose.ENCRYPT));
            }
        }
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

    protected void deleteCertificatesFromTruststore(List<String> certificateCNs) {
        final Domain currentDomain = domainProvider.getCurrentDomain();
        multiDomainCryptoService.removeCertificatesFromTrustStore(currentDomain, certificateCNs);
    }

}
