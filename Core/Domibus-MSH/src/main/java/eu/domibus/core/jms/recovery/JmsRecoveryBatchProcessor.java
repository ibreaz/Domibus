package eu.domibus.core.jms.recovery;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.List;

import static com.codahale.metrics.MetricRegistry.name;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class JmsRecoveryBatchProcessor {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryBatchProcessor.class);

    private final JmsRecoveryPersistenceService jmsRecoveryPersistenceService;

    private final JmsRecoveryPublisher jmsRecoveryPublisher;

    private final JmsRecoveryPolicy jmsRecoveryPolicy;

    private final MetricRegistry metricRegistry;

    private final DomibusShutdownService domibusShutdownService;

    public JmsRecoveryBatchProcessor(JmsRecoveryPersistenceService jmsRecoveryPersistenceService, JmsRecoveryPublisher jmsRecoveryPublisher,
                             JmsRecoveryPolicy jmsRecoveryPolicy, MetricRegistry metricRegistry,
                             DomibusShutdownService domibusShutdownService) {
        this.jmsRecoveryPersistenceService = jmsRecoveryPersistenceService;
        this.jmsRecoveryPublisher = jmsRecoveryPublisher;
        this.jmsRecoveryPolicy = jmsRecoveryPolicy;
        this.metricRegistry = metricRegistry;
        this.domibusShutdownService = domibusShutdownService;
    }

    @Timer(clazz = JmsRecoveryBatchProcessor.class, value = "recoverPendingBatches")
    @Counter(clazz = JmsRecoveryBatchProcessor.class, value = "recoverPendingBatches")
    public void recoverPendingBatches(Domain domain) {
        if (isShutdownRequested(domain)) {
            return;
        }
        if (!jmsRecoveryPolicy.isRecoveryEnabled()) {
            LOG.debug("Skipping JMS recovery scan in domain [{}]: recovery is disabled", domain.getCode());
            return;
        }
        // Finish this scan's maintenance before checking shutdown again at the replay boundary.
        Date now = new Date();
        Date expiryCutoff = new Date(now.getTime() - jmsRecoveryPolicy.getMaxRecoveryAgeMillis());
        int maxBatchesPerScan = jmsRecoveryPolicy.getMaxBatchesPerScan();
        List<JmsRecoveryBatch> expiredBatches = jmsRecoveryPersistenceService.findAndMarkExpiredBatches(expiryCutoff, now, maxBatchesPerScan);
        for (JmsRecoveryBatch batch : expiredBatches) {
            // The separate database transaction has committed the sticky exhausted flag before this diagnostic.
            LOG.error("JMS recovery batch [{}] for message [{}] in domain [{}] exceeded its maximum recovery age; created [{}], attempts [{}]. Automatic retries stopped; manual intervention is required",
                    batch.getEntityId(), batch.getMessageId(), domain.getCode(), batch.getCreationTime(), batch.getAttempts());
        }
        cleanupExhaustedBatches(domain.getCode(), now, maxBatchesPerScan);
        List<JmsRecoveryBatch> overdueBatches = jmsRecoveryPersistenceService.findAndMarkOverdueBatchesForAlert(
                new Date(now.getTime() - jmsRecoveryPolicy.getOverdueThresholdMillis()), now, expiryCutoff, maxBatchesPerScan);
        for (JmsRecoveryBatch batch : overdueBatches) {
            // Report overdue work before replay; a blocked JMS call delays the next scan and its diagnostics.
            LOG.error("JMS recovery batch [{}] for message [{}] in domain [{}] is overdue since [{}]; attempts [{}]. Recovery will continue",
                    batch.getEntityId(), batch.getMessageId(), domain.getCode(), batch.getCreationTime(), batch.getAttempts());
        }
        List<Long> dueBatchIds = jmsRecoveryPersistenceService.findDueBatchIds(now, expiryCutoff, maxBatchesPerScan);
        LOG.debug("Found [{}] due JMS recovery batches in domain [{}] at [{}]", dueBatchIds.size(), domain.getCode(), now);
        for (Long id : dueBatchIds) {
            // Never abandon a batch after publication: its delete or retry scheduling must finish first.
            if (isShutdownRequested(domain)) {
                return;
            }
            try {
                // Quartz owns the execution thread and its domain/security context for the entire scan.
                recoverBatch(domain.getCode(), id);
            } catch (RuntimeException failure) {
                LOG.error("JMS recovery execution failed for batch [{}] in domain [{}]; the persisted batch is retained for subsequent processing",
                        id, domain.getCode(), failure);
            }
        }
    }

    private boolean isShutdownRequested(Domain domain) {
        if (!domibusShutdownService.isStopping()) {
            return false;
        }
        LOG.trace("Stopping JMS recovery scan in domain [{}] at a batch boundary for application shutdown", domain.getCode());
        return true;
    }

    private void cleanupExhaustedBatches(String domain, Date now, int maxBatchesPerScan) {
        try {
            long retentionMillis = jmsRecoveryPolicy.getExhaustedRetentionMillis();
            if (retentionMillis == 0) {
                LOG.debug("Skipping exhausted JMS recovery batch cleanup in domain [{}]: retention cleanup is disabled", domain);
                return;
            }
            Date cutoff = new Date(now.getTime() - retentionMillis);
            int deleted = jmsRecoveryPersistenceService.deleteExhaustedBatches(cutoff, maxBatchesPerScan);
            if (deleted > 0) {
                LOG.info("Deleted [{}] exhausted JMS recovery batches in domain [{}] exhausted at or before [{}]",
                        deleted, domain, cutoff);
            }
        } catch (RuntimeException failure) {
            LOG.warn("Could not clean up exhausted JMS recovery batches in domain [{}]; notification recovery will continue", domain, failure);
        }
    }

    void recoverBatch(String domain, long id) {
        // Internal calls bypass metrics advice; measure the full operation, including its collaborators' commits.
        com.codahale.metrics.Counter methodCounter = metricRegistry.counter(name(JmsRecoveryBatchProcessor.class, "recoverBatch", "counter"));
        methodCounter.inc();
        try (com.codahale.metrics.Timer.Context methodTimer = metricRegistry.timer(name(JmsRecoveryBatchProcessor.class, "recoverBatch", "timer")).time()) {
            if (!jmsRecoveryPolicy.isRecoveryEnabled()) {
                LOG.debug("Skipping JMS recovery batch [{}] in domain [{}]: recovery is disabled", id, domain);
                return;
            }
            // Keep the row due until completion or backoff so an interrupted attempt can be retried.
            // Recheck age at each attempt: an earlier publish may have blocked since the due IDs were selected.
            Date now = new Date();
            Date expiryCutoff = new Date(now.getTime() - jmsRecoveryPolicy.getMaxRecoveryAgeMillis());
            JmsRecoveryBatch batch = jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, expiryCutoff);
            if (batch == null) {
                LOG.debug("Skipping JMS recovery batch [{}] in domain [{}]: the batch is no longer due, active or within its recovery age limit", id, domain);
                return;
            }
            try {
                List<JmsMessageSnapshot> snapshots = jmsRecoveryPersistenceService.deserializeSnapshots(batch);
                LOG.debug("Recovering JMS batch [{}] for message [{}] in domain [{}] on attempt [{}] with [{}] messages",
                        batch.getEntityId(), batch.getMessageId(), domain, batch.getAttempts(), snapshots.size());
                jmsRecoveryPublisher.publishRecoveredMessages(snapshots);
                LOG.debug("Committed JMS publication for batch [{}] for message [{}] in domain [{}] with [{}] recovered messages",
                        batch.getEntityId(), batch.getMessageId(), domain, snapshots.size());
                // Delete only after all synchronized JMS sessions have committed successfully.
                jmsRecoveryPersistenceService.deleteRecoveredBatch(batch);
                LOG.info("Recovered JMS batch [{}] for message [{}] in domain [{}] on attempt [{}]; published [{}] messages and removed the recovery batch",
                        batch.getEntityId(), batch.getMessageId(), domain, batch.getAttempts(), snapshots.size());
            } catch (RuntimeException failure) {
                LOG.warn("JMS recovery batch [{}] for message [{}] in domain [{}] failed on attempt [{}]; scheduling another recovery attempt",
                        batch.getEntityId(), batch.getMessageId(), domain, batch.getAttempts(), failure);
                long delay = jmsRecoveryPolicy.calculateRetryDelayMillis(batch.getAttempts());
                Date nextAttempt = new Date(System.currentTimeMillis() + delay);
                jmsRecoveryPersistenceService.scheduleNextRecoveryAttempt(batch, nextAttempt, failure);
                LOG.debug("Requested next attempt for JMS recovery batch [{}] for message [{}] in domain [{}] at [{}], after [{}] ms",
                        batch.getEntityId(), batch.getMessageId(), domain, nextAttempt, delay);
            }
        } finally {
            methodCounter.dec();
        }
    }
}
