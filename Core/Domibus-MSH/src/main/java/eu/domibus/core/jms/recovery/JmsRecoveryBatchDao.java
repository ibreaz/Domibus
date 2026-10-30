package eu.domibus.core.jms.recovery;

import eu.domibus.core.dao.BasicDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;

/**
 * Database operations for recovery batches; transaction boundaries belong to the service.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Repository
public class JmsRecoveryBatchDao extends BasicDao<JmsRecoveryBatch> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryBatchDao.class);

    private static final int MAX_IDS_PER_DELETE = 1000;

    public JmsRecoveryBatchDao() {
        super(JmsRecoveryBatch.class);
    }

    public List<Long> findDueBatchIds(Date now, Date expiryCutoff, int limit) {
        return em.createNamedQuery("JmsRecoveryBatch.findDue", Long.class)
                .setParameter("now", now).setParameter("expiryCutoff", expiryCutoff)
                .setMaxResults(limit).getResultList();
    }

    public JmsRecoveryBatch recordRecoveryAttempt(long id, Date now, Date expiryCutoff) {
        int changed = em.createNamedQuery("JmsRecoveryBatch.recordAttempt")
                .setParameter("id", id).setParameter("now", now)
                .setParameter("expiryCutoff", expiryCutoff).executeUpdate();
        if (changed == 0) {
            LOG.trace("Skipping attempt recording for JMS recovery batch [{}]: no active batch is due at [{}] and created after [{}] with this ID",
                    id, now, expiryCutoff);
            return null;
        }
        LOG.trace("Recorded an attempt for JMS recovery batch [{}]; awaiting database transaction completion", id);
        return read(id);
    }

    public void delete(long id) {
        int changed = em.createNamedQuery("JmsRecoveryBatch.delete")
                .setParameter("id", id).executeUpdate();
        LOG.debug("JMS recovery delete affected [{}] rows for batch [{}]; awaiting database transaction completion", changed, id);
    }

    public void updateNextRecoveryAttempt(long id, Date nextAttempt, String error) {
        int changed = em.createNamedQuery("JmsRecoveryBatch.updateRetry")
                .setParameter("next", nextAttempt).setParameter("error", error)
                .setParameter("id", id).executeUpdate();
        if (changed == 0) {
            LOG.warn("Could not schedule JMS recovery batch [{}] at [{}]: no active batch matches this ID", id, nextAttempt);
        } else {
            LOG.trace("Updated next attempt for JMS recovery batch [{}] to [{}]; awaiting database transaction completion", id, nextAttempt);
        }
    }

    public List<JmsRecoveryBatch> findOverdueBatches(Date cutoff, Date expiryCutoff, int limit) {
        return em.createNamedQuery("JmsRecoveryBatch.findOverdue", JmsRecoveryBatch.class)
                .setParameter("cutoff", cutoff).setParameter("expiryCutoff", expiryCutoff)
                .setMaxResults(limit).getResultList();
    }

    public boolean updateLastAlert(long id, Date cutoff, Date now, Date expiryCutoff) {
        int changed = em.createNamedQuery("JmsRecoveryBatch.updateLastAlert")
                .setParameter("now", now).setParameter("id", id)
                .setParameter("cutoff", cutoff).setParameter("expiryCutoff", expiryCutoff)
                .executeUpdate();
        if (changed != 1) {
            LOG.trace("Skipping overdue alert for JMS recovery batch [{}]: alert timestamp update affected [{}] rows; the batch may be unavailable, expired, exhausted or already alerted since [{}]",
                    id, changed, cutoff);
        }
        return changed == 1;
    }

    public List<Long> findExpiredBatchIds(Date expiryCutoff, int limit) {
        return em.createNamedQuery("JmsRecoveryBatch.findExpired", Long.class)
                .setParameter("expiryCutoff", expiryCutoff)
                .setMaxResults(limit).getResultList();
    }

    public JmsRecoveryBatch markBatchAsExhausted(long id, Date expiryCutoff, Date now) {
        int changed = em.createNamedQuery("JmsRecoveryBatch.markExhausted")
                .setParameter("id", id).setParameter("expiryCutoff", expiryCutoff)
                .setParameter("now", now)
                .executeUpdate();
        if (changed == 0) {
            LOG.trace("Skipping exhaustion of JMS recovery batch [{}]: no non-exhausted batch created at or before [{}] matches this ID",
                    id, expiryCutoff);
            return null;
        }
        LOG.debug("Marked JMS recovery batch [{}] as exhausted; awaiting database transaction completion", id);
        return read(id);
    }

    public List<Long> findExhaustedBatchIdsForCleanup(Date cutoff, int limit) {
        return em.createNamedQuery("JmsRecoveryBatch.findExhaustedForCleanup", Long.class)
                .setParameter("cutoff", cutoff)
                .setMaxResults(limit).getResultList();
    }

    public int deleteExhaustedBatches(List<Long> ids, Date cutoff) {
        int deleted = 0;
        // Oracle limits an IN clause to 1000 values, even when the configured scan size is larger.
        for (int start = 0; start < ids.size(); start += MAX_IDS_PER_DELETE) {
            List<Long> batchIds = ids.subList(start, Math.min(start + MAX_IDS_PER_DELETE, ids.size()));
            deleted += em.createNamedQuery("JmsRecoveryBatch.deleteExhausted")
                    .setParameter("ids", batchIds).setParameter("cutoff", cutoff).executeUpdate();
        }
        LOG.debug("JMS recovery exhausted-batch cleanup affected [{}] rows exhausted at or before [{}]; awaiting database transaction completion",
                deleted, cutoff);
        return deleted;
    }
}
