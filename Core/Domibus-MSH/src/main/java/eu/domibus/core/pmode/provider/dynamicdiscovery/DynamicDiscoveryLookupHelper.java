package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @author Cosmin Baciu
 * @since 5.1.1
 */
@Service
public class DynamicDiscoveryLookupHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryLookupHelper.class);

    protected DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao;
    protected CertificateService certificateService;

    public DynamicDiscoveryLookupHelper(DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao, CertificateService certificateService) {
        this.dynamicDiscoveryLookupDao = dynamicDiscoveryLookupDao;
        this.certificateService = certificateService;
    }

    @Transactional
    public List<DynamicDiscoveryLookupEntity> deleteFromDatabaseExpiredDdcFinalRecipients(Date dateLimit) {
        LOG.info("Getting the DDC final recipients which were not discovered more recently than [{}]", dateLimit);

        final List<DynamicDiscoveryLookupEntity> finalRecipientsNotDiscoveredInTheLastPeriod = dynamicDiscoveryLookupDao.findFinalRecipientsNotDiscoveredInTheLastPeriod(dateLimit);
        final List<String> finalRecipients = finalRecipientsNotDiscoveredInTheLastPeriod.stream().map(discoveryLookupEntity -> discoveryLookupEntity.getFinalRecipientValue()).collect(Collectors.toList());

        LOG.info("Deleting [{}] from database the DDC final recipients not discovered more recently than [{}] with the following final recipients: [{}]", finalRecipients.size(), dateLimit, finalRecipients);
        dynamicDiscoveryLookupDao.deleteAll(finalRecipientsNotDiscoveredInTheLastPeriod);

        return finalRecipientsNotDiscoveredInTheLastPeriod;
    }

    /**
     * Saves discovery metadata for routing and retention, keyed by source: FINAL_RECIPIENT uses
     * the recipient; PARTY_TO requires its context hash and stores a null finalRecipient even when
     * the message carries that property. PARTY_NAME is the resolved internal name, separate from CN.
     * Records the signing certificate fingerprint and current update time; this time can also result
     * from restoring cached discovery metadata, not necessarily a fresh SMP network request.
     */
    @Transactional
    public void saveDynamicDiscoveryLookupTime(String finalRecipientValue,
                                               String finalRecipientUrl,
                                               String partyName,
                                               String partyType,
                                               List<String> partyProcessNames,
                                               String certificateCn,
                                               final X509Certificate certificate,
                                               DynamicDiscoveryValueSource dynamicDiscoveryValueSource,
                                               String lookupKey) {
        LOG.debug("Saving the discovery time for final recipient [{}] and party name [{}]", finalRecipientValue, partyName);

        DynamicDiscoveryLookupEntity lookupEntity = getDynamicDiscoveryLookupEntity(finalRecipientValue, lookupKey, dynamicDiscoveryValueSource);
        final boolean newLookup = lookupEntity == null;
        if (lookupEntity == null) {
            LOG.info("Creating DDC lookup entity for final recipient [{}] and party name [{}]", finalRecipientValue, partyName);
            lookupEntity = new DynamicDiscoveryLookupEntity();
        }

        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isPartyToLookup()) {
            LOG.debug("Persisting PARTY_TO context [{}] independently of final recipient [{}]", lookupKey, finalRecipientValue);
            lookupEntity.setLookupKey(lookupKey);
            lookupEntity.setFinalRecipientValue(null);
        } else {
            lookupEntity.setFinalRecipientValue(finalRecipientValue);
        }

        lookupEntity.setFinalRecipientUrl(finalRecipientUrl);
        lookupEntity.setPartyName(partyName);
        lookupEntity.setPartyType(partyType);
        lookupEntity.setPartyProcesses(partyProcessNames);
        lookupEntity.setCn(certificateCn);
        lookupEntity.setDynamicDiscoveryValueSource(dynamicDiscoveryValueSource);

        if (certificate == null) {
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_004, "Could not save the dynamic discovery lookup entity: provided X509 certificate is null");
        }

        lookupEntity.setSubject(certificate.getSubjectDN().getName());
        lookupEntity.setSerial(certificate.getSerialNumber() + "");
        lookupEntity.setIssuerSubject(certificate.getIssuerDN().getName());
        final String fingerprint = certificateService.extractFingerprints(certificate);
        lookupEntity.setFingerprint(fingerprint);

        final Date dynamicDiscoveryUpdateTime = new Date();
        lookupEntity.setDynamicDiscoveryTime(dynamicDiscoveryUpdateTime);


        LOG.debug("Saving/updating DDC lookup details [{}]", lookupEntity);
        try {
            if (newLookup) {
                dynamicDiscoveryLookupDao.create(lookupEntity);
            } else {
                LOG.debug("Updated managed DDC lookup entity [{}]; transaction commit persists the changes", lookupEntity.getEntityId());
            }
        } catch (DataIntegrityViolationException e) {
            //in a cluster environment, a DDC lookup entity can be created/updated in parallel and a unique constraint is raised
            //in case a constraint violation occurs we don't do anything because the other node added the latest data in parallel
            LOG.warn("Could not create or update DDC lookup entity with entity id [{}]. It could be that another node updated the same entity in parallel", lookupEntity.getEntityId(), e);
        }
    }

    /**
     * Selects an existing row by the source's own key so PARTY_TO and FINAL_RECIPIENT cannot reuse
     * each other's rows. Rejects a missing PARTY_TO key or unsupported source rather than falling
     * back to party-name matching; a valid key without a row returns null for creation.
     */
    protected DynamicDiscoveryLookupEntity getDynamicDiscoveryLookupEntity(String finalRecipientValue,
                                                                           String lookupKey,
                                                                           DynamicDiscoveryValueSource dynamicDiscoveryValueSource) {
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            LOG.debug("Looking for DDC lookup entity by final recipient value [{}]", finalRecipientValue);
            DynamicDiscoveryLookupEntity lookupEntity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipientValue);
            if (lookupEntity == null) {
                LOG.debug("No DDC lookup entity found for final recipient [{}]", finalRecipientValue);
                return null;
            }
            return lookupEntity;
        }
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isPartyToLookup()) {
            if (StringUtils.isBlank(lookupKey)) {
                throw new DomibusCoreException("Cannot persist PARTY_TO discovery without its lookup key");
            }
            LOG.debug("Looking for PARTY_TO DDC lookup entity by key [{}]", lookupKey);
            DynamicDiscoveryLookupEntity lookupEntity = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey);
            if (lookupEntity == null) {
                LOG.debug("No PARTY_TO DDC lookup entity found for key [{}]", lookupKey);
                return null;
            }
            return lookupEntity;
        }
        throw new DomibusCoreException("Unsupported dynamic discovery value source: " + dynamicDiscoveryValueSource);

    }

}
