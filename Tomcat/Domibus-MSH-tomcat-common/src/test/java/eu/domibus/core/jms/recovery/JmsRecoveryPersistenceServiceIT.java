package eu.domibus.core.jms.recovery;

import com.fasterxml.jackson.databind.JsonNode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.jms.spi.InternalJmsMessage;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;

import static eu.domibus.test.common.DomibusMTDomains.DOMAIN_DEFAULT;
import static eu.domibus.test.common.DomibusMTDomains.DOMAIN_RED;
import static eu.domibus.test.common.DomibusMTDomains.getDomain;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class JmsRecoveryPersistenceServiceIT extends AbstractJmsRecoveryIT {

    private List<JmsMessageSnapshot> snapshots() {
        InternalJmsMessage message = new InternalJmsMessage();
        message.setContent("success");
        message.setProperty("BODY", "serialized notification");
        message.setProperty("DOMAIN", domainContextProvider.getCurrentDomain().getCode());
        message.setProperty("EVENT_CLASS", "notification.class");
        message.setJmsCorrelationId("correlation");
        message.setPriority(8);
        JmsMessageSnapshot text = JmsMessageSnapshot.snapshot(message, "queue.one", null);
        message.setMessageType(InternalJmsMessage.MessageType.MAP_MESSAGE);
        return List.of(text, JmsMessageSnapshot.snapshot(message, "queue.two", null));
    }

    @Test
    void savedBatchSurvivesRollbackOfTheCallingTransaction() {
        long id = new TransactionTemplate(platformTransactionManager).execute(status -> {
            long saved = jmsRecoveryPersistenceService.saveRecoveryBatch("message", snapshots());
            status.setRollbackOnly();
            return saved;
        });

        assertEquals(List.of(id), jmsRecoveryPersistenceService.findDueBatchIds(new Date(), new Date(0), 10));
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    }

    @Test
    void committedBatchPreservesTextAndMapSnapshotsWithoutMessageMetadata() throws Exception {
        List<JmsMessageSnapshot> expected = snapshots();
        long id = jmsRecoveryPersistenceService.saveRecoveryBatch("deleted-message", expected);
        Date now = new Date();
        assertEquals(List.of(id), jmsRecoveryPersistenceService.findDueBatchIds(now, new Date(0), 10));
        JmsRecoveryBatch batch = jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, new Date(0));
        assertNotNull(batch);
        JsonNode content = objectMapper.readTree(batch.getSnapshots());
        assertTrue(content.isObject());
        assertEquals(2, content.path("snapshots").size());
        List<JmsMessageSnapshot> restored = jmsRecoveryPersistenceService.deserializeSnapshots(batch);
        assertEquals(expected, restored);
        assertEquals(InternalJmsMessage.MessageType.TEXT_MESSAGE, restored.get(0).toInternalJmsMessage().getMessageType());
        assertEquals(InternalJmsMessage.MessageType.MAP_MESSAGE, restored.get(1).toInternalJmsMessage().getMessageType());
        assertEquals(expected.get(1).properties(), restored.get(1).toInternalJmsMessage().getProperties());
        assertEquals(1, batch.getAttempts());
        jmsRecoveryPersistenceService.deleteRecoveredBatch(batch);
        assertNull(readRecoveryBatch(id));
    }

    @Test
    void interruptedAttemptRemainsDueAcrossTransactions() {
        long id = jmsRecoveryPersistenceService.saveRecoveryBatch("message", snapshots());
        Date now = new Date();
        JmsRecoveryBatch interrupted = jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, new Date(0));
        assertEquals(1, interrupted.getAttempts());

        // A new transaction must see the unfinished attempt without completion or backoff.
        assertEquals(List.of(id), jmsRecoveryPersistenceService.findDueBatchIds(now, new Date(0), 10));
        JmsRecoveryBatch retried = jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, new Date(0));
        assertEquals(2, retried.getAttempts());
        assertEquals(interrupted.getSnapshots(), retried.getSnapshots());
        jmsRecoveryPersistenceService.deleteRecoveredBatch(retried);
        assertTrue(jmsRecoveryPersistenceService.findDueBatchIds(now, new Date(0), 10).isEmpty());
    }

    @Test
    void skipsMissingBatchAndFutureRetryWithoutRecordingAnAttempt() {
        long id = jmsRecoveryPersistenceService.saveRecoveryBatch("message", snapshots());
        Date now = new Date();
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(-1L, now, new Date(0)));
        assertEquals(0, readRecoveryBatch(id).getAttempts());

        JmsRecoveryBatch batch = jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, new Date(0));
        Date retryAt = new Date(now.getTime() + 60000);
        jmsRecoveryPersistenceService.scheduleNextRecoveryAttempt(batch, retryAt, new DomibusCoreException("retry later"));
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, new Date(0)));
        assertEquals(1, readRecoveryBatch(id).getAttempts());
        assertEquals(2, jmsRecoveryPersistenceService.recordRecoveryAttempt(id, retryAt, new Date(0)).getAttempts());
    }

    @Test
    void escalationDoesNotRewriteAttemptsOrBackoffAndIsRateLimited() {
        long id = jmsRecoveryPersistenceService.saveRecoveryBatch("message", snapshots());
        Date now = new Date(System.currentTimeMillis() + 1000);
        JmsRecoveryBatch batch = jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, new Date(0));
        Date retryAt = new Date(now.getTime() + 120000);
        jmsRecoveryPersistenceService.scheduleNextRecoveryAttempt(batch, retryAt, new DomibusCoreException("do not persist sensitive provider text"));
        Date cutoff = new Date(now.getTime() - 1);
        assertEquals(1, jmsRecoveryPersistenceService.findAndMarkOverdueBatchesForAlert(cutoff, now, new Date(0), 10).size());
        assertEquals(1, readRecoveryBatch(id).getAttempts());
        assertEquals(retryAt.getTime(), readRecoveryBatch(id).getNextAttempt().getTime());
        assertTrue(jmsRecoveryPersistenceService.findAndMarkOverdueBatchesForAlert(cutoff, now, new Date(0), 10).isEmpty());
        assertEquals(DomibusCoreException.class.getName(), readRecoveryBatch(id).getLastError());
        assertTrue(jmsRecoveryPersistenceService.findDueBatchIds(now, new Date(0), 10).isEmpty());
        assertEquals(List.of(id), jmsRecoveryPersistenceService.findDueBatchIds(retryAt, new Date(0), 10));
    }

    @Test
    void expiryAtTheBoundaryRetainsRecoveryDataAndStaysExhaustedAcrossTransactionsOrALongerAgeLimit() {
        long id = jmsRecoveryPersistenceService.saveRecoveryBatch("expired-message", snapshots());
        Date now = new Date(System.currentTimeMillis() + 1000);
        JmsRecoveryBatch batch = jmsRecoveryPersistenceService.recordRecoveryAttempt(id, now, new Date(0));
        Date retryAt = new Date(now.getTime() + 120000);
        jmsRecoveryPersistenceService.scheduleNextRecoveryAttempt(batch, retryAt, new DomibusCoreException("broker unavailable"));
        Date expiryCutoff = new Date(now.getTime() - 21600000L);
        setCreationTime(id, expiryCutoff);

        List<JmsRecoveryBatch> expired = jmsRecoveryPersistenceService.findAndMarkExpiredBatches(expiryCutoff, now, 10);

        assertEquals(1, expired.size());
        JmsRecoveryBatch exhausted = expired.get(0);
        assertEquals(id, exhausted.getEntityId());
        assertTrue(exhausted.isExhausted());
        assertEquals(now, exhausted.getExhaustedAt());
        assertEquals(expiryCutoff, exhausted.getCreationTime());
        assertEquals("expired-message", exhausted.getMessageId());
        assertEquals(batch.getSnapshots(), exhausted.getSnapshots());
        assertEquals(snapshots(), jmsRecoveryPersistenceService.deserializeSnapshots(exhausted));
        assertEquals(1, exhausted.getAttempts());
        assertEquals(retryAt, exhausted.getNextAttempt());
        assertEquals(DomibusCoreException.class.getName(), exhausted.getLastError());
        assertNull(exhausted.getLastAlert());

        assertTrue(jmsRecoveryPersistenceService.findAndMarkExpiredBatches(expiryCutoff, new Date(now.getTime() + 1000), 10).isEmpty());
        assertEquals(now, readRecoveryBatch(id).getExhaustedAt(), "Repeated scans must not restart retention");
        // Moving the cutoff earlier represents increasing the configured maximum recovery age.
        Date longerAgeCutoff = new Date(expiryCutoff.getTime() - 21600000L);
        assertTrue(jmsRecoveryPersistenceService.findDueBatchIds(retryAt, longerAgeCutoff, 10).isEmpty());
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(id, retryAt, longerAgeCutoff));
        assertTrue(jmsRecoveryPersistenceService.findAndMarkOverdueBatchesForAlert(now, retryAt, longerAgeCutoff, 10).isEmpty());
        jmsRecoveryPersistenceService.scheduleNextRecoveryAttempt(batch, new Date(retryAt.getTime() + 1000), new DomibusJMSException("late retry update"));
        assertNotNull(readRecoveryBatch(id));
        assertEquals(1, readRecoveryBatch(id).getAttempts());
        assertEquals(retryAt.getTime(), readRecoveryBatch(id).getNextAttempt().getTime());
        assertEquals(expiryCutoff.getTime(), readRecoveryBatch(id).getCreationTime().getTime());
        assertEquals(DomibusCoreException.class.getName(), readRecoveryBatch(id).getLastError());
        assertNull(readRecoveryBatch(id).getLastAlert());
    }

    @Test
    void ageFilteringProtectsUnmarkedExpiryBacklog() {
        long oldestId = jmsRecoveryPersistenceService.saveRecoveryBatch("oldest", snapshots());
        long boundaryId = jmsRecoveryPersistenceService.saveRecoveryBatch("boundary", snapshots());
        long activeId = jmsRecoveryPersistenceService.saveRecoveryBatch("active", snapshots());
        Date now = new Date(System.currentTimeMillis() + 1000);
        Date expiryCutoff = new Date(now.getTime() - 21600000L);
        setCreationTime(oldestId, new Date(expiryCutoff.getTime() - 1));
        setCreationTime(boundaryId, expiryCutoff);
        setCreationTime(activeId, new Date(expiryCutoff.getTime() + 1));

        assertEquals(List.of(activeId), jmsRecoveryPersistenceService.findDueBatchIds(now, expiryCutoff, 10));
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(oldestId, now, expiryCutoff));
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(boundaryId, now, expiryCutoff));
        assertEquals(List.of(activeId), jmsRecoveryPersistenceService.findAndMarkOverdueBatchesForAlert(now, now, expiryCutoff, 10)
                .stream().map(JmsRecoveryBatch::getEntityId).toList());

        assertEquals(List.of(oldestId), jmsRecoveryPersistenceService.findAndMarkExpiredBatches(expiryCutoff, now, 1)
                .stream().map(JmsRecoveryBatch::getEntityId).toList());
        assertFalse(readRecoveryBatch(boundaryId).isExhausted());
        assertEquals(List.of(activeId), jmsRecoveryPersistenceService.findDueBatchIds(now, expiryCutoff, 10));
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(boundaryId, now, expiryCutoff));
        assertNull(readRecoveryBatch(boundaryId).getLastAlert());
        assertEquals(0, readRecoveryBatch(boundaryId).getAttempts());
        assertEquals(List.of(boundaryId), jmsRecoveryPersistenceService.findAndMarkExpiredBatches(expiryCutoff, now, 1)
                .stream().map(JmsRecoveryBatch::getEntityId).toList());
        assertTrue(jmsRecoveryPersistenceService.findAndMarkExpiredBatches(expiryCutoff, now, 1).isEmpty());
        assertNotNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(activeId, now, expiryCutoff));
    }

    @Test
    void aSelectedBatchCannotStartAnAttemptAtItsExpiryBoundary() {
        long id = jmsRecoveryPersistenceService.saveRecoveryBatch("selected-before-expiry", snapshots());
        Date created = new Date(System.currentTimeMillis() - 21600000L);
        inRecoveryTransaction(() -> em.createNativeQuery("update TB_JMS_RECOVERY set CREATION_TIME = :created, NEXT_ATTEMPT = :created where ID_PK = :id")
                .setParameter("created", created).setParameter("id", id).executeUpdate());
        Date beforeExpiry = new Date(created.getTime() + 21600000L - 1);
        assertEquals(List.of(id), jmsRecoveryPersistenceService.findDueBatchIds(beforeExpiry, new Date(created.getTime() - 1), 10));

        Date atExpiry = new Date(created.getTime() + 21600000L);
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(id, atExpiry, created));

        assertEquals(0, readRecoveryBatch(id).getAttempts());
        assertFalse(readRecoveryBatch(id).isExhausted());
    }

    @Test
    void recoveryOperationsUseTheCurrentDomainSchema() {
        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
        long defaultId = jmsRecoveryPersistenceService.saveRecoveryBatch("default-message", snapshots());
        JmsRecoveryBatch defaultBatch = readRecoveryBatch(defaultId);
        assertEquals(DOMAIN_DEFAULT, jmsRecoveryPersistenceService.deserializeSnapshots(defaultBatch).get(0).properties().get("DOMAIN"));

        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_RED));
        assertNull(readRecoveryBatch(defaultId));
        assertTrue(jmsRecoveryPersistenceService.findDueBatchIds(new Date(), new Date(0), 10).isEmpty());
        long redId = jmsRecoveryPersistenceService.saveRecoveryBatch("red-message", snapshots());
        Date now = new Date();
        assertEquals(List.of(redId), jmsRecoveryPersistenceService.findDueBatchIds(now, new Date(0), 10));
        assertNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(defaultId, now, new Date(0)));
        jmsRecoveryPersistenceService.deleteRecoveredBatch(defaultBatch);
        assertNotNull(readRecoveryBatch(redId));
        assertEquals(DOMAIN_RED, jmsRecoveryPersistenceService.deserializeSnapshots(readRecoveryBatch(redId)).get(0).properties().get("DOMAIN"));
        assertEquals(List.of(redId), jmsRecoveryPersistenceService.findAndMarkExpiredBatches(new Date(now.getTime() + 1000), now, 10)
                .stream().map(JmsRecoveryBatch::getEntityId).toList());

        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
        assertNull(readRecoveryBatch(redId));
        assertFalse(readRecoveryBatch(defaultId).isExhausted());
        assertEquals(0, readRecoveryBatch(defaultId).getAttempts());
        assertEquals(List.of(defaultId), jmsRecoveryPersistenceService.findDueBatchIds(new Date(), new Date(0), 10));
        assertNotNull(jmsRecoveryPersistenceService.recordRecoveryAttempt(defaultId, new Date(), new Date(0)));
        jmsRecoveryPersistenceService.deleteRecoveredBatch(defaultBatch);
        assertNull(readRecoveryBatch(defaultId));

        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_RED));
        assertTrue(readRecoveryBatch(redId).isExhausted());
        assertEquals(0, readRecoveryBatch(redId).getAttempts());
    }

    @Test
    void cleanupIsBoundedAndUsesExhaustionTimeInsteadOfCreationTime() {
        Date cutoff = new Date(System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(60));
        long oldest = createExhaustedBatch("oldest", new Date(cutoff.getTime() - 1));
        long boundary = createExhaustedBatch("boundary", cutoff);
        long recent = createExhaustedBatch("recent", new Date(cutoff.getTime() + 1));
        long missingTimestamp = createExhaustedBatch("no-exhaustion-time", null);
        long pending = jmsRecoveryPersistenceService.saveRecoveryBatch("pending", snapshots());
        // An old creation date must not shorten retention for recently exhausted or pending batches.
        Date oldCreationTime = new Date(cutoff.getTime() - java.util.concurrent.TimeUnit.DAYS.toMillis(1));
        setCreationTime(recent, oldCreationTime);
        setCreationTime(pending, oldCreationTime);

        assertEquals(1, jmsRecoveryPersistenceService.deleteExhaustedBatches(cutoff, 1));
        assertNull(readRecoveryBatch(oldest));
        assertNotNull(readRecoveryBatch(boundary));
        assertEquals(1, jmsRecoveryPersistenceService.deleteExhaustedBatches(cutoff, 1));
        assertNull(readRecoveryBatch(boundary));
        assertEquals(0, jmsRecoveryPersistenceService.deleteExhaustedBatches(cutoff, 10));
        assertNotNull(readRecoveryBatch(recent));
        assertNotNull(readRecoveryBatch(missingTimestamp));
        assertNotNull(readRecoveryBatch(pending));
    }

    @Test
    void cleanupDeletesOnlyFromTheCurrentDomain() {
        Date exhaustedAt = new Date(System.currentTimeMillis() - 1000);
        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
        long defaultId = createExhaustedBatch("default-exhausted", exhaustedAt);
        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_RED));
        long redId = createExhaustedBatch("red-exhausted", exhaustedAt);

        assertEquals(1, jmsRecoveryPersistenceService.deleteExhaustedBatches(new Date(), 10));
        assertNull(readRecoveryBatch(redId));
        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
        assertNotNull(readRecoveryBatch(defaultId));
        assertEquals(1, jmsRecoveryPersistenceService.deleteExhaustedBatches(new Date(), 10));
        assertNull(readRecoveryBatch(defaultId));
    }

    private long createExhaustedBatch(String messageId, Date exhaustedAt) {
        long id = jmsRecoveryPersistenceService.saveRecoveryBatch(messageId, snapshots());
        inRecoveryTransaction(() -> {
            JmsRecoveryBatch batch = em.find(JmsRecoveryBatch.class, id);
            batch.setExhausted(true);
            batch.setExhaustedAt(exhaustedAt);
            return null;
        });
        return id;
    }

    private void setCreationTime(long id, Date creationTime) {
        inRecoveryTransaction(() -> em.createNativeQuery("update TB_JMS_RECOVERY set CREATION_TIME = :created where ID_PK = :id")
                .setParameter("created", creationTime).setParameter("id", id).executeUpdate());
    }
}
