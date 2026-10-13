package eu.domibus.core.jms.recovery;

import eu.domibus.api.earchive.DomibusEArchiveException;
import eu.domibus.api.earchive.EArchiveBatchEntity;
import eu.domibus.api.earchive.EArchiveBatchStatus;
import eu.domibus.api.earchive.EArchiveBatchUserMessage;
import eu.domibus.api.earchive.EArchiveRequestType;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.core.earchive.EArchiveBatchDao;
import eu.domibus.core.earchive.EArchiveBatchUserMessageDao;
import eu.domibus.core.earchive.EArchiveTestUtils;
import eu.domibus.core.earchive.EArchivingDefaultService;
import eu.domibus.core.earchive.eark.DomibusEARKSIPResult;
import eu.domibus.core.earchive.eark.FileSystemEArchivePersistence;
import eu.domibus.core.earchive.listener.EArchiveListener;
import eu.domibus.messaging.MessageConstants;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.TransactionRolledBackException;
import org.apache.activemq.command.ActiveMQMessage;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVING_NOTIFICATION_DETAILS_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_ENABLED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Exercises the eArchive listener and completion transaction, with filesystem export isolated from broker failures.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class EArchiveCompletionJmsRecoveryIT extends AbstractJmsRecoveryIT {

    private static final String MANIFEST_CHECKSUM = "completed-archive-checksum";

    @Autowired
    private EArchiveListener eArchiveListener;

    @Autowired
    private EArchivingDefaultService eArchivingDefaultService;

    @Autowired
    private EArchiveBatchDao eArchiveBatchDao;

    @Autowired
    private EArchiveBatchUserMessageDao eArchiveBatchUserMessageDao;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    @TempDir
    private Path archiveDirectory;

    private FileSystemEArchivePersistence fileSystemEArchivePersistence;

    private Object originalFileSystemEArchivePersistence;

    private Object originalEArchiveNotificationQueue;

    private Map<String, String> originalMdcContext;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private EArchiveBatchEntity eArchiveBatchEntity;

    private UserMessageLog userMessageLog;

    private String messageId;

    private String queueName;

    @BeforeEach
    void prepareArchiveCompletion() throws Exception {
        originalMdcContext = MDC.getCopyOfContextMap();
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        setRecoveryProperty(DOMIBUS_EARCHIVING_NOTIFICATION_DETAILS_ENABLED, "false");
        messageId = UUID.randomUUID() + "@archive-recovery.domibus.eu";
        queueName = "domibus.jms.recovery.archive.it." + UUID.randomUUID();
        createRecoveryQueue(queueName);
        userMessageLog = itTestsService.createUserMessageAndUserMessageLog(messageId, new Date(),
                eu.domibus.common.MSHRole.SENDING, eu.domibus.common.MessageStatus.ACKNOWLEDGED,
                false, true, "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC", null, false);
        eArchiveBatchEntity = EArchiveTestUtils.createEArchiveBatchEntity(UUID.randomUUID().toString(),
                EArchiveRequestType.MANUAL, EArchiveBatchStatus.QUEUED, new Date(),
                userMessageLog.getEntityId(), userMessageLog.getEntityId(), 1, archiveDirectory.toString());
        inRecoveryTransaction(() -> {
            eArchiveBatchDao.create(eArchiveBatchEntity);
            eArchiveBatchUserMessageDao.create(eArchiveBatchEntity,
                    List.of(new EArchiveBatchUserMessage(userMessageLog.getEntityId(), messageId)));
            return null;
        });

        fileSystemEArchivePersistence = mock(FileSystemEArchivePersistence.class);
        when(fileSystemEArchivePersistence.createEArkSipStructure(any(), anyList(), isNull(), isNull()))
                .thenReturn(new DomibusEARKSIPResult(archiveDirectory, MANIFEST_CHECKSUM));
        originalFileSystemEArchivePersistence = ReflectionTestUtils.getField(eArchiveListener, "fileSystemEArchivePersistence");
        ReflectionTestUtils.setField(eArchiveListener, "fileSystemEArchivePersistence", fileSystemEArchivePersistence);
        originalEArchiveNotificationQueue = ReflectionTestUtils.getField(eArchivingDefaultService, "eArchiveNotificationQueue");
        ReflectionTestUtils.setField(eArchivingDefaultService, "eArchiveNotificationQueue", new ActiveMQQueue(queueName));
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);
    }

    @AfterEach
    void restoreArchiveCompletion() {
        try {
            if (jmsRecoveryBrokerFaults != null) {
                jmsRecoveryBrokerFaults.close();
                while (jmsRecoveryBrokerFaults.receive(queueName) != null) {
                    // The isolated notification queue has no running application listener.
                }
            }
        } finally {
            if (originalFileSystemEArchivePersistence != null) {
                ReflectionTestUtils.setField(eArchiveListener, "fileSystemEArchivePersistence", originalFileSystemEArchivePersistence);
            }
            if (originalEArchiveNotificationQueue != null) {
                ReflectionTestUtils.setField(eArchivingDefaultService, "eArchiveNotificationQueue", originalEArchiveNotificationQueue);
            }
            try {
                if (eArchiveBatchEntity != null) {
                    inRecoveryTransaction(() -> {
                        List<EArchiveBatchUserMessage> batchMessages = eArchiveBatchUserMessageDao.getBatchMessageList(eArchiveBatchEntity.getEntityId(), null, null);
                        for (EArchiveBatchUserMessage batchMessage : batchMessages) {
                            eArchiveBatchUserMessageDao.delete(batchMessage);
                        }
                        EArchiveBatchEntity persistedBatch = eArchiveBatchDao.read(eArchiveBatchEntity.getEntityId());
                        if (persistedBatch != null) {
                            eArchiveBatchDao.delete(persistedBatch);
                        }
                        return null;
                    });
                }
                if (messageId != null) {
                    itTestsService.deleteAllMessages(messageId);
                }
            } finally {
                backendConnectorMock.clear();
                if (originalMdcContext == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(originalMdcContext);
                }
            }
        }
    }

    @Test
    void recoversExportNotificationWithoutMarkingTheCommittedBatchFailedOrExportingAgain() throws Exception {
        failFirstJmsCommitAfterCheckingExport();

        assertDoesNotThrow(this::processExportRequest);

        Date exportedDate = assertCommittedExport();
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        List<Long> batchIds = findDueRecoveryBatchIds();
        assertEquals(1, batchIds.size());
        JmsRecoveryBatch jmsRecoveryBatch = readRecoveryBatch(batchIds.get(0));
        assertEquals(eArchiveBatchEntity.getBatchId(), jmsRecoveryBatch.getMessageId());
        List<JmsMessageSnapshot> snapshots = jmsRecoveryPersistenceService.deserializeSnapshots(jmsRecoveryBatch);
        assertEquals(1, snapshots.size());
        JmsMessageSnapshot snapshot = snapshots.get(0);
        assertEquals(queueName, snapshot.destination());
        assertEquals(eArchiveBatchEntity.getBatchId(), snapshot.properties().get(MessageConstants.BATCH_ID));
        assertEquals(String.valueOf(eArchiveBatchEntity.getEntityId()), snapshot.properties().get(MessageConstants.BATCH_ENTITY_ID));
        assertEquals(EArchiveBatchStatus.EXPORTED.name(), snapshot.properties().get(MessageConstants.NOTIFICATION_TYPE));

        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(jmsRecoveryBatch.getEntityId()));
        receiveNotification(EArchiveBatchStatus.EXPORTED);
        assertEquals(exportedDate, assertCommittedExport());
        verify(fileSystemEArchivePersistence).createEArkSipStructure(any(), anyList(), isNull(), isNull());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void disabledRecoveryPreservesTheOriginalFailedBatchHandlingAfterExportCommits() throws Exception {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
        failFirstJmsCommitAfterCheckingExport();

        assertDoesNotThrow(this::processExportRequest);

        assertFailedBatch(true);
        assertEquals(2, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertTrue(findDueRecoveryBatchIds().isEmpty());
        receiveNotification(EArchiveBatchStatus.FAILED);
        verify(fileSystemEArchivePersistence).createEArkSipStructure(any(), anyList(), isNull(), isNull());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void notificationSendFailureRollsBackCompletionAndUsesTheOriginalErrorHandler() throws Exception {
        jmsRecoveryBrokerFaults.setBeforeSend(() -> {
            if (jmsRecoveryBrokerFaults.getSendAttempts() == 1) {
                throw new JMSException("Injected notification send failure before eArchive completion commits");
            }
        });

        assertDoesNotThrow(this::processExportRequest);

        assertFailedBatch(false);
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertTrue(findDueRecoveryBatchIds().isEmpty());
        receiveNotification(EArchiveBatchStatus.FAILED);
        verify(fileSystemEArchivePersistence).createEArkSipStructure(any(), anyList(), isNull(), isNull());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void filesystemFailureStillMarksTheBatchFailedWithoutSchedulingRecovery() throws Exception {
        when(fileSystemEArchivePersistence.createEArkSipStructure(any(), anyList(), isNull(), isNull()))
                .thenThrow(new DomibusEArchiveException("Injected filesystem export failure"));

        assertDoesNotThrow(this::processExportRequest);

        assertFailedBatch(false);
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertTrue(findDueRecoveryBatchIds().isEmpty());
        receiveNotification(EArchiveBatchStatus.FAILED);
        verify(fileSystemEArchivePersistence).createEArkSipStructure(any(), anyList(), isNull(), isNull());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    private void processExportRequest() throws JMSException {
        Domain currentDomain = domainContextProvider.getCurrentDomain();
        ActiveMQMessage request = new ActiveMQMessage();
        request.setJMSType(EArchiveBatchStatus.EXPORTED.name());
        request.setStringProperty(MessageConstants.BATCH_ID, eArchiveBatchEntity.getBatchId());
        request.setStringProperty(MessageConstants.BATCH_ENTITY_ID, String.valueOf(eArchiveBatchEntity.getEntityId()));
        request.setStringProperty(MessageConstants.DOMAIN, currentDomain.getCode());
        try {
            eArchiveListener.onMessage(request);
        } finally {
            // Listener cleanup clears its thread context; subsequent assertions use the test's domain.
            domainContextProvider.setCurrentDomain(currentDomain);
        }
    }

    private void failFirstJmsCommitAfterCheckingExport() {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            if (jmsRecoveryBrokerFaults.getCommitAttempts() == 1) {
                assertCommittedExport();
                throw new TransactionRolledBackException("Injected local JMS commit failure after eArchive completion committed");
            }
        });
    }

    private Date assertCommittedExport() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactionTemplate.execute(status -> {
            EArchiveBatchEntity committedBatch = eArchiveBatchDao.read(eArchiveBatchEntity.getEntityId());
            assertEquals(EArchiveBatchStatus.EXPORTED, committedBatch.getEArchiveBatchStatus());
            assertEquals(MANIFEST_CHECKSUM, committedBatch.getManifestChecksum());
            assertNull(committedBatch.getMessage());
            assertNull(committedBatch.getDomibusCode());
            UserMessageLog committedMessageLog = userMessageLogDao.findByEntityId(userMessageLog.getEntityId());
            assertEquals(MessageStatus.ACKNOWLEDGED, committedMessageLog.getMessageStatus());
            assertNotNull(committedMessageLog.getExported());
            return committedMessageLog.getExported();
        });
    }

    private void assertFailedBatch(boolean exportCommitted) {
        inRecoveryTransaction(() -> {
            EArchiveBatchEntity failedBatch = eArchiveBatchDao.read(eArchiveBatchEntity.getEntityId());
            assertEquals(EArchiveBatchStatus.FAILED, failedBatch.getEArchiveBatchStatus());
            assertNotNull(failedBatch.getMessage());
            assertNotNull(failedBatch.getDomibusCode());
            UserMessageLog persistedMessageLog = userMessageLogDao.findByEntityId(userMessageLog.getEntityId());
            assertEquals(MessageStatus.ACKNOWLEDGED, persistedMessageLog.getMessageStatus());
            if (exportCommitted) {
                assertEquals(MANIFEST_CHECKSUM, failedBatch.getManifestChecksum());
                assertNotNull(persistedMessageLog.getExported());
            } else {
                assertNull(failedBatch.getManifestChecksum());
                assertNull(persistedMessageLog.getExported());
            }
            return null;
        });
    }

    private Message receiveNotification(EArchiveBatchStatus status) throws JMSException {
        Message notification = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(notification);
        assertEquals(eArchiveBatchEntity.getBatchId(), notification.getStringProperty(MessageConstants.BATCH_ID));
        assertEquals(eArchiveBatchEntity.getEntityId(), notification.getLongProperty(MessageConstants.BATCH_ENTITY_ID));
        assertEquals(status.name(), notification.getStringProperty(MessageConstants.NOTIFICATION_TYPE));
        assertEquals(domainContextProvider.getCurrentDomain().getCode(), notification.getStringProperty(MessageConstants.DOMAIN));
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        return notification;
    }

    private List<Long> findDueRecoveryBatchIds() {
        return jmsRecoveryPersistenceService.findDueBatchIds(new Date(), new Date(0), 10);
    }
}
