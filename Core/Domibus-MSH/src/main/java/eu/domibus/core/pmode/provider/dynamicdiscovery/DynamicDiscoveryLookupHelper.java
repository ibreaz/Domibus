package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.persistence.PersistenceException;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Objects;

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
    public List<DynamicDiscoveryLookupEntity> deleteFromDatabaseDdcLookupsByPartyNames(List<String> partyNames) {
        final List<DynamicDiscoveryLookupEntity> lookups = dynamicDiscoveryLookupDao.findByPartyNames(partyNames);
        LOG.info("Deleting [{}] DDC lookup rows for removed parties [{}]", lookups.size(), partyNames);
        dynamicDiscoveryLookupDao.deleteAll(lookups);
        return lookups;
    }

    /**
     * Deletes the lookups not refreshed since the given date, except a FINAL_RECIPIENT lookup that
     * designates a static party. That lookup is the only record that SMP, not the static PMode URL,
     * routes its final recipient: sending reads it before choosing the URL, so without it a message
     * sent or resent later would use the PMode URL, which for an access point shared by several
     * tenants is the sending tenant's own URL. The static party and its certificates are not removed
     * by the discovery cleanup either. A PARTY_TO lookup is not kept, because a static PARTY_TO
     * receiver is always sent to its PMode URL.
     *
     * @param staticPartyNames internal names of the parties statically defined in the current PMode
     * @return the deleted lookups
     */
    @Transactional
    public List<DynamicDiscoveryLookupEntity> deleteFromDatabaseExpiredDdcLookups(Date dateLimit, Collection<String> staticPartyNames) {
        final List<DynamicDiscoveryLookupEntity> expiredLookups = dynamicDiscoveryLookupDao.findLookupsNotDiscoveredInTheLastPeriod(dateLimit);
        final List<DynamicDiscoveryLookupEntity> lookupsToDelete = new ArrayList<>();
        for (DynamicDiscoveryLookupEntity expiredLookup : expiredLookups) {
            if (isFinalRecipientLookupOfStaticParty(expiredLookup, staticPartyNames)) {
                LOG.debug("Keeping the expired DDC lookup of final recipient [{}]: it routes to static party [{}]",
                        expiredLookup.getFinalRecipientValue(), expiredLookup.getPartyName());
                continue;
            }
            lookupsToDelete.add(expiredLookup);
        }
        LOG.info("Deleting [{}] of the [{}] DDC lookup rows with discovery time before [{}]; the others route final recipients to static parties",
                lookupsToDelete.size(), expiredLookups.size(), dateLimit);
        dynamicDiscoveryLookupDao.deleteAll(lookupsToDelete);
        return lookupsToDelete;
    }

    /**
     * Tells whether the lookup was made by final recipient and designates one of the given static
     * parties. Party names are matched ignoring case, as party lookups by name do.
     */
    private boolean isFinalRecipientLookupOfStaticParty(DynamicDiscoveryLookupEntity lookup, Collection<String> staticPartyNames) {
        final DynamicDiscoveryValueSource lookupSource = lookup.getDynamicDiscoveryValueSource();
        final boolean partyToLookup = lookupSource != null && lookupSource.isPartyToLookup();
        if (partyToLookup || lookup.getFinalRecipientValue() == null) {
            return false;
        }
        for (String staticPartyName : staticPartyNames) {
            if (StringUtils.equalsIgnoreCase(staticPartyName, lookup.getPartyName())) {
                return true;
            }
        }
        return false;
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
                                               String discoveredEndpointUrl,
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

        lookupEntity.setFinalRecipientUrl(discoveredEndpointUrl);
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
        if (newLookup) {
            createLookupOrVerifyConcurrentInsert(lookupEntity);
        } else {
            LOG.debug("Updated managed DDC lookup entity [{}]; transaction commit persists the changes", lookupEntity.getEntityId());
        }
    }

    /**
     * Isolates insertion failure from the caller. A duplicate is successful only when the committed
     * row contains the same routing and recorded SIGN-certificate metadata; this is not a comparison
     * of ENCRYPT aliases or a guarantee of atomic PMode/truststore updates. Different concurrent
     * discovery results must not be silently accepted and subsequently cached as if they were saved.
     */
    private void createLookupOrVerifyConcurrentInsert(DynamicDiscoveryLookupEntity lookupEntity) {
        try {
            dynamicDiscoveryLookupDao.createInNewTransaction(lookupEntity);
        } catch (PersistenceException | DataIntegrityViolationException exception) {
            if (!isUniqueConstraintViolation(exception)) {
                LOG.debug("DDC lookup insertion failed for a reason other than a unique constraint violation", exception);
                throw exception;
            }
            final DynamicDiscoveryLookupEntity committedLookup = lookupEntity.getDynamicDiscoveryValueSource().isPartyToLookup()
                    ? dynamicDiscoveryLookupDao.findByPartyToLookupKeyInNewTransaction(lookupEntity.getLookupKey())
                    : dynamicDiscoveryLookupDao.findByFinalRecipientInNewTransaction(lookupEntity.getFinalRecipientValue());
            if (committedLookup == null || !hasSameDiscoveredConfiguration(lookupEntity, committedLookup)) {
                LOG.warn("Cannot reuse concurrent DDC lookup for source [{}], recipient [{}], key [{}]: committed row is absent or has different discovery data",
                        lookupEntity.getDynamicDiscoveryValueSource(), lookupEntity.getFinalRecipientValue(), lookupEntity.getLookupKey(), exception);
                throw exception;
            }
            LOG.info("Reusing concurrently created DDC lookup [{}] with identical discovery data for party [{}]",
                    committedLookup.getEntityId(), committedLookup.getPartyName(), exception);
        }
    }

    /** Uses Hibernate's constraint classification; the caller separately verifies the lookup key and discovery data. */
    private boolean isUniqueConstraintViolation(Throwable exception) {
        final ConstraintViolationException constraintViolation = ExceptionUtils.throwableOfType(exception, ConstraintViolationException.class);
        return constraintViolation != null && constraintViolation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE;
    }

    /** Compares persisted discovery data, excluding generated IDs, audit fields and lookup timestamps. */
    private boolean hasSameDiscoveredConfiguration(DynamicDiscoveryLookupEntity requested, DynamicDiscoveryLookupEntity committed) {
        return Objects.equals(requested.getDynamicDiscoveryValueSource(), committed.getDynamicDiscoveryValueSource())
                && Objects.equals(requested.getLookupKey(), committed.getLookupKey())
                && Objects.equals(requested.getFinalRecipientValue(), committed.getFinalRecipientValue())
                && Objects.equals(requested.getPartyName(), committed.getPartyName())
                && Objects.equals(requested.getPartyType(), committed.getPartyType())
                && Objects.equals(requested.getPartyProcesses(), committed.getPartyProcesses())
                && Objects.equals(requested.getFinalRecipientUrl(), committed.getFinalRecipientUrl())
                && Objects.equals(requested.getCn(), committed.getCn())
                && Objects.equals(requested.getFingerprint(), committed.getFingerprint());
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
