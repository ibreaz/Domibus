package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.core.dao.BasicDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.TypedQuery;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author Cosmin Baciu
 * @since 5.1.1
 */
@Repository
public class DynamicDiscoveryLookupDao extends BasicDao<DynamicDiscoveryLookupEntity> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryLookupDao.class);

    private static final int MAX_PARTY_NAMES_PER_QUERY = 1000;

    public DynamicDiscoveryLookupDao() {
        super(DynamicDiscoveryLookupEntity.class);
    }

    /** Reads only internal party names and recorded SIGN fingerprints, from both discovery sources. */
    @Transactional(readOnly = true)
    public Map<String, Set<String>> findCertificateFingerprintsByPartyNames(List<String> partyNames) {
        if (partyNames.isEmpty()) {
            LOG.debug("No party names supplied for discovery lookup selection");
            return Map.of();
        }
        final TypedQuery<Object[]> query = em.createNamedQuery("DynamicDiscoveryLookupEntity.findCertificateFingerprintsByPartyNames", Object[].class);
        return findCertificateFingerprintsInBatches(partyNames, query);
    }

    /** Keeps the expiry cutoff when selecting SIGN evidence; an undated lookup cannot authorize expiry cleanup. */
    @Transactional(readOnly = true)
    public Map<String, Set<String>> findExpiredCertificateFingerprints(List<String> partyNames, Date dateLimit) {
        if (partyNames.isEmpty()) {
            LOG.debug("No party names supplied for expired discovery fingerprint selection");
            return Map.of();
        }
        final TypedQuery<Object[]> query = em.createNamedQuery("DynamicDiscoveryLookupEntity.findExpiredCertificateFingerprints", Object[].class)
                .setParameter("DDC_TIME", dateLimit);
        return findCertificateFingerprintsInBatches(partyNames, query);
    }

    private Map<String, Set<String>> findCertificateFingerprintsInBatches(List<String> partyNames, TypedQuery<Object[]> query) {
        final Map<String, Set<String>> fingerprintsByPartyName = new HashMap<>();
        // Hibernate 5 on JEE8 does not split Oracle IN lists exceeding 1000 values.
        for (int start = 0; start < partyNames.size(); start += MAX_PARTY_NAMES_PER_QUERY) {
            final List<String> batchNames = partyNames.subList(start, Math.min(start + MAX_PARTY_NAMES_PER_QUERY, partyNames.size()));
            final List<Object[]> rows = query.setParameter("PARTY_NAMES", batchNames).getResultList();
            for (Object[] row : rows) {
                final String partyName = (String) row[0];
                final String fingerprint = (String) row[1];
                if (StringUtils.isNotBlank(fingerprint)) {
                    fingerprintsByPartyName.computeIfAbsent(partyName, key -> new HashSet<>()).add(fingerprint);
                }
            }
        }
        return fingerprintsByPartyName;
    }

    /**
     * Commits a new lookup independently so a concurrent unique-key violation rolls back only
     * this insertion, not the caller's transaction. Called through the Spring DAO proxy; the
     * caller handles the exception after this transaction has ended. The lookup can therefore
     * remain committed even if the caller later rolls back. Existing-row updates do not use this method.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createInNewTransaction(DynamicDiscoveryLookupEntity lookupEntity) {
        create(lookupEntity);
    }

    /** Reads the competing committed row outside the caller's potentially older repeatable-read snapshot. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public DynamicDiscoveryLookupEntity findByFinalRecipientInNewTransaction(String finalRecipient) {
        return findByFinalRecipient(finalRecipient);
    }

    /** Reads the competing committed PARTY_TO row without reusing the caller's transaction snapshot. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public DynamicDiscoveryLookupEntity findByPartyToLookupKeyInNewTransaction(String lookupKey) {
        return findByPartyToLookupKey(lookupKey);
    }

    public DynamicDiscoveryLookupEntity findByFinalRecipient(String finalRecipient) {
        if (StringUtils.isBlank(finalRecipient)) {
            return null;
        }

        final TypedQuery<DynamicDiscoveryLookupEntity> query = this.em.createNamedQuery("DynamicDiscoveryLookupEntity.findByFinalRecipient", DynamicDiscoveryLookupEntity.class);
        query.setParameter("FINAL_RECIPIENT", finalRecipient);
        return DataAccessUtils.singleResult(query.getResultList());
    }

    /**
     * Replaces party-name lookup with the complete persisted PARTY_TO key, avoiding reuse across
     * distinct message contexts. Returns null for a blank/missing key; does not reuse legacy unkeyed rows.
     */
    public DynamicDiscoveryLookupEntity findByPartyToLookupKey(String lookupKey) {
        if (StringUtils.isBlank(lookupKey)) {
            LOG.debug("No PARTY_TO lookup key provided; skipping lookup read");
            return null;
        }

        final TypedQuery<DynamicDiscoveryLookupEntity> query = this.em.createNamedQuery("DynamicDiscoveryLookupEntity.findByPartyToLookupKey", DynamicDiscoveryLookupEntity.class);
        query.setParameter("LOOKUP_KEY", lookupKey);
        return DataAccessUtils.singleResult(query.getResultList());
    }

    @Transactional
    public void createOrUpdate(DynamicDiscoveryLookupEntity discoveryLookupEntity) {
        if (discoveryLookupEntity.getEntityId() > 0) {
            LOG.debug("Updating DDC lookup entry with entity id [{}]", discoveryLookupEntity.getEntityId());
            update(discoveryLookupEntity);
            return;
        }
        //create
        LOG.debug("Creating DDC lookup entry [{}]", discoveryLookupEntity);
        create(discoveryLookupEntity);
    }

    /**
     * Finds internal party names for which every lookup has a known time older than the cutoff.
     * An active or undated reference, from either discovery source, prevents expiry of the party.
     */
    public List<String> findPartiesNotDiscoveredInTheLastPeriod(Date dateLimit) {
        final TypedQuery<String> query = em.createNamedQuery("DynamicDiscoveryLookupEntity.findPartiesNotDiscoveredInTheLastPeriod", String.class);
        query.setParameter("DDC_TIME", dateLimit);
        return query.getResultList();
    }

    /**
     * Returns internal party names with a recent or undated lookup from either source. Party-age
     * cleanup uses this list to retain references even when the party's own timestamp is older;
     * legacy unkeyed rows also participate in this protection.
     */
    public List<String> findPartyNamesWithActiveLookups(Date dateLimit) {
        final TypedQuery<String> query = em.createNamedQuery("DynamicDiscoveryLookupEntity.findPartyNamesWithActiveLookups", String.class);
        query.setParameter("DDC_TIME", dateLimit);
        return query.getResultList();
    }

    /**
     * Finds expired lookup rows for all discovery sources using the specified date limit.
     */
    public List<DynamicDiscoveryLookupEntity> findLookupsNotDiscoveredInTheLastPeriod(Date dateLimit) {
        final TypedQuery<DynamicDiscoveryLookupEntity> query = em.createNamedQuery("DynamicDiscoveryLookupEntity.findLookupsNotDiscoveredInTheLastPeriod", DynamicDiscoveryLookupEntity.class);
        query.setParameter("DDC_TIME", dateLimit);
        return query.getResultList();
    }
}
