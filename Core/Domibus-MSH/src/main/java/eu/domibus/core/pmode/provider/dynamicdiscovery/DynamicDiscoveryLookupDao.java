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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static eu.domibus.core.message.UserMessageLogDao.IN_CLAUSE_MAX_SIZE;

/**
 * @author Cosmin Baciu
 * @since 5.1.1
 */
@Repository
public class DynamicDiscoveryLookupDao extends BasicDao<DynamicDiscoveryLookupEntity> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryLookupDao.class);

    public DynamicDiscoveryLookupDao() {
        super(DynamicDiscoveryLookupEntity.class);
    }

    /**
     * Selects all discovery sources by internal party name, without an expiry cutoff. As with fingerprint
     * selection, bounds each IN clause and keeps the EntityManager open while reusing the query across batches.
     */
    @Transactional(readOnly = true)
    public List<DynamicDiscoveryLookupEntity> findByPartyNames(List<String> partyNames) {
        if (partyNames.isEmpty()) {
            LOG.debug("No party names supplied for discovery lookup selection");
            return List.of();
        }
        final TypedQuery<DynamicDiscoveryLookupEntity> query = em.createNamedQuery("DynamicDiscoveryLookupEntity.findByPartyNames", DynamicDiscoveryLookupEntity.class);
        final List<DynamicDiscoveryLookupEntity> lookups = new ArrayList<>();
        for (int start = 0; start < partyNames.size(); start += IN_CLAUSE_MAX_SIZE) {
            final List<String> batchNames = partyNames.subList(start, Math.min(start + IN_CLAUSE_MAX_SIZE, partyNames.size()));
            lookups.addAll(query.setParameter("PARTY_NAMES", batchNames).getResultList());
        }
        return lookups;
    }

    /**
     * Reads recorded SIGN fingerprints for the supplied internal party names in the current domain, including
     * both FINAL_RECIPIENT and PARTY_TO lookups. Manual party removal has no discovery-age cutoff.
     * A read transaction keeps the EntityManager open while the same query is reused across batches,
     * including when the caller has no transaction.
     *
     * @param partyNames internal dynamic-party names, not PartyId values or certificate aliases
     * @return distinct nonblank SIGN fingerprints grouped by party name; parties without fingerprints are omitted
     */
    @Transactional(readOnly = true)
    public Map<String, Set<String>> findCertificateFingerprintsByPartyNames(List<String> partyNames) {
        if (partyNames.isEmpty()) {
            LOG.debug("No party names supplied for discovery lookup selection");
            return Map.of();
        }
        final TypedQuery<Object[]> query = em.createNamedQuery("DynamicDiscoveryLookupEntity.findCertificateFingerprintsByPartyNames", Object[].class);
        return findCertificateFingerprintsInBatches(partyNames, query);
    }

    /**
     * Reads SIGN fingerprints only from discovery lookups strictly older than the expiry cutoff. An undated lookup
     * cannot supply evidence for expiry cleanup. The caller separately determines which parties have no active lookups.
     * A read transaction keeps the EntityManager open while the same query is reused across batches,
     * including when the caller has no transaction.
     *
     * @param partyNames internal names of parties selected for expiry cleanup
     * @param dateLimit exclusive upper bound for the lookup's last discovery time
     * @return distinct nonblank SIGN fingerprints grouped by party name
     */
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

    /**
     * Executes the fingerprint projection in batches of at most 1000 party names because Hibernate 5 on JEE8 does not
     * split oversized Oracle IN predicates. Merges every batch without discarding alternative SIGN fingerprints for
     * the same party. Existing query predicates, including the expiry cutoff when present, are retained for each batch.
     *
     * @param query projection returning internal party name followed by the recorded SIGN fingerprint
     * @return merged fingerprint sets, excluding blank fingerprints
     */
    private Map<String, Set<String>> findCertificateFingerprintsInBatches(List<String> partyNames, TypedQuery<Object[]> query) {
        final Map<String, Set<String>> fingerprintsByPartyName = new HashMap<>();
        for (int start = 0; start < partyNames.size(); start += IN_CLAUSE_MAX_SIZE) {
            final List<String> batchNames = partyNames.subList(start, Math.min(start + IN_CLAUSE_MAX_SIZE, partyNames.size()));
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

    /** Reads the competing committed FINAL_RECIPIENT row of one lookup context without reusing the caller's transaction snapshot. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public DynamicDiscoveryLookupEntity findByFinalRecipientLookupKeyInNewTransaction(String lookupKey) {
        return findByFinalRecipientLookupKey(lookupKey);
    }

    /** Reads the competing committed PARTY_TO row without reusing the caller's transaction snapshot. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public DynamicDiscoveryLookupEntity findByPartyToLookupKeyInNewTransaction(String lookupKey) {
        return findByPartyToLookupKey(lookupKey);
    }

    /**
     * Returns the most recently discovered FINAL_RECIPIENT lookup of the final recipient, or null when it has none.
     * A final recipient can have one lookup per document type and process, so this does not select the lookup of
     * a particular message; use {@link #findByFinalRecipientLookupKey(String)} for that.
     */
    public DynamicDiscoveryLookupEntity findByFinalRecipient(String finalRecipient) {
        if (StringUtils.isBlank(finalRecipient)) {
            return null;
        }

        final TypedQuery<DynamicDiscoveryLookupEntity> query = this.em.createNamedQuery("DynamicDiscoveryLookupEntity.findByFinalRecipient", DynamicDiscoveryLookupEntity.class);
        query.setParameter("FINAL_RECIPIENT", finalRecipient);
        query.setMaxResults(1);
        final List<DynamicDiscoveryLookupEntity> mostRecentLookup = query.getResultList();
        return DataAccessUtils.singleResult(mostRecentLookup);
    }

    /**
     * Reads the FINAL_RECIPIENT lookup of one complete lookup context: final recipient, document type and process.
     * Returns null for a blank key or when that context has no lookup; it never returns the lookup of another
     * document type of the same final recipient, nor a PARTY_TO lookup.
     */
    public DynamicDiscoveryLookupEntity findByFinalRecipientLookupKey(String lookupKey) {
        if (StringUtils.isBlank(lookupKey)) {
            LOG.debug("No FINAL_RECIPIENT lookup key provided; skipping lookup read");
            return null;
        }

        final TypedQuery<DynamicDiscoveryLookupEntity> query = this.em.createNamedQuery("DynamicDiscoveryLookupEntity.findByFinalRecipientLookupKey", DynamicDiscoveryLookupEntity.class);
        query.setParameter("LOOKUP_KEY", lookupKey);
        return DataAccessUtils.singleResult(query.getResultList());
    }

    /**
     * Reads the final recipient's lookup that has no lookup key: a lookup saved before one lookup was kept per
     * document type and process, when a final recipient had a single lookup. Returns the most recent one, or null.
     */
    public DynamicDiscoveryLookupEntity findFinalRecipientLookupWithoutKey(String finalRecipient) {
        if (StringUtils.isBlank(finalRecipient)) {
            LOG.debug("No final recipient provided; skipping the read of its lookup without a key");
            return null;
        }

        final TypedQuery<DynamicDiscoveryLookupEntity> query = this.em.createNamedQuery("DynamicDiscoveryLookupEntity.findFinalRecipientLookupsWithoutKey", DynamicDiscoveryLookupEntity.class);
        query.setParameter("FINAL_RECIPIENT", finalRecipient);
        query.setMaxResults(1);
        final List<DynamicDiscoveryLookupEntity> mostRecentLookupWithoutKey = query.getResultList();
        return DataAccessUtils.singleResult(mostRecentLookupWithoutKey);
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
