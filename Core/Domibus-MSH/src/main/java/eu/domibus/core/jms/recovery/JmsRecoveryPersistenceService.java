package eu.domibus.core.jms.recovery;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;
import java.util.Objects;

import static eu.domibus.api.exceptions.DomibusCoreErrorCode.DOM_001;
import static eu.domibus.api.property.DomibusGeneralConstants.JSON_MAPPER_BEAN;

/**
 * Persists recovery batches; batch-processing writes are called by the nontransactional Quartz processor.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class JmsRecoveryPersistenceService {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryPersistenceService.class);

    private final ObjectMapper objectMapper;

    private final JmsRecoveryBatchDao jmsRecoveryBatchDao;

    public JmsRecoveryPersistenceService(JmsRecoveryBatchDao jmsRecoveryBatchDao, @Qualifier(JSON_MAPPER_BEAN) ObjectMapper objectMapper) {
        this.jmsRecoveryBatchDao = jmsRecoveryBatchDao;
        this.objectMapper = objectMapper;
    }

    /** Commit captured notifications independently of any caller transaction. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Timer(clazz = JmsRecoveryPersistenceService.class, value = "saveRecoveryBatch")
    @Counter(clazz = JmsRecoveryPersistenceService.class, value = "saveRecoveryBatch")
    public long saveRecoveryBatch(String messageId, List<JmsMessageSnapshot> snapshots) {
        if (snapshots == null) {
            throw new DomibusJMSException("JMS recovery batch snapshots must not be null");
        }
        LOG.debug("Persisting JMS recovery batch for message [{}] with [{}] snapshots",
                messageId, snapshots.size());
        JmsRecoveryBatch batch = new JmsRecoveryBatch();
        batch.setMessageId(messageId);
        JmsRecoveryBatchContent batchContent = new JmsRecoveryBatchContent();
        batchContent.setSnapshots(snapshots);
        try {
            batch.setSnapshots(objectMapper.writeValueAsString(batchContent));
        } catch (JsonProcessingException ex) {
            throw new DomibusJMSException(DOM_001, "Could not serialize JMS recovery batch", ex);
        }
        batch.setNextAttempt(new Date());
        jmsRecoveryBatchDao.create(batch);
        return batch.getEntityId();
    }

    public List<Long> findDueBatchIds(Date now, Date expiryCutoff, int limit) {
        return jmsRecoveryBatchDao.findDueBatchIds(now, expiryCutoff, limit);
    }

    /** Record an attempt before publishing; clustered Quartz coordinates execution. */
    @Transactional
    public JmsRecoveryBatch recordRecoveryAttempt(long id, Date now, Date expiryCutoff) {
        return jmsRecoveryBatchDao.recordRecoveryAttempt(id, now, expiryCutoff);
    }

    @Transactional
    public void deleteRecoveredBatch(JmsRecoveryBatch batch) {
        LOG.debug("Deleting JMS recovery batch [{}] for message [{}] after successful JMS publication",
                batch.getEntityId(), batch.getMessageId());
        jmsRecoveryBatchDao.delete(batch.getEntityId());
    }

    @Transactional
    public void scheduleNextRecoveryAttempt(JmsRecoveryBatch batch, Date nextAttempt, RuntimeException failure) {
        LOG.debug("Scheduling JMS recovery batch [{}] for message [{}] at [{}] after failure [{}]",
                batch.getEntityId(), batch.getMessageId(), nextAttempt, failure.getClass().getName());
        // Exception class is useful without persisting potentially sensitive provider exception text.
        jmsRecoveryBatchDao.updateNextRecoveryAttempt(batch.getEntityId(), nextAttempt, failure.getClass().getName());
    }

    /**
     * Find overdue batches eligible for logging and update their last-alert time to avoid logging them on every scan.
     */
    @Transactional
    public List<JmsRecoveryBatch> findAndMarkOverdueBatchesForAlert(Date cutoff, Date now, Date expiryCutoff, int limit) {
        return jmsRecoveryBatchDao.findOverdueBatches(cutoff, expiryCutoff, limit).stream()
                .filter(batch -> jmsRecoveryBatchDao.updateLastAlert(batch.getEntityId(), cutoff, now, expiryCutoff)).toList();
    }

    /** Retain expired snapshots for manual intervention; increasing the age limit does not reactivate them. */
    @Transactional
    public List<JmsRecoveryBatch> findAndMarkExpiredBatches(Date expiryCutoff, Date now, int limit) {
        return jmsRecoveryBatchDao.findExpiredBatchIds(expiryCutoff, limit).stream()
                .map(id -> jmsRecoveryBatchDao.markBatchAsExhausted(id, expiryCutoff, now))
                .filter(Objects::nonNull).toList();
    }

    /** Delete a bounded set of exhausted batches after their retention period, without loading their snapshots. */
    @Transactional
    public int deleteExhaustedBatches(Date cutoff, int limit) {
        List<Long> ids = jmsRecoveryBatchDao.findExhaustedBatchIdsForCleanup(cutoff, limit);
        return jmsRecoveryBatchDao.deleteExhaustedBatches(ids, cutoff);
    }

    public List<JmsMessageSnapshot> deserializeSnapshots(JmsRecoveryBatch batch) {
        LOG.debug("Decoding JMS snapshots for recovery batch [{}] for message [{}]",
                batch.getEntityId(), batch.getMessageId());
        try {
            String content = batch.getSnapshots();
            JsonNode contentNode = content == null ? null : objectMapper.readTree(content);
            if (contentNode == null || contentNode.isNull()) {
                throw new DomibusJMSException("JMS recovery batch " + batch.getEntityId() + " has no content");
            }
            if (!contentNode.isObject()) {
                throw new DomibusJMSException("JMS recovery batch " + batch.getEntityId() + " requires a JSON object");
            }
            JmsRecoveryBatchContent batchContent = objectMapper.treeToValue(contentNode, JmsRecoveryBatchContent.class);
            if (batchContent.getSnapshots() == null) {
                throw new DomibusJMSException("JMS recovery batch " + batch.getEntityId() + " has no snapshots");
            }
            return batchContent.getSnapshots();
        } catch (JsonProcessingException ex) {
            throw new DomibusJMSException(DOM_001, "Could not deserialize JMS recovery batch " + batch.getEntityId(), ex);
        }
    }
}
