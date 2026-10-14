package eu.domibus.core.jms.recovery;

import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.ReceiptEntity;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.UserMessageRaw;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.common.NotificationType;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.message.ReceiptDao;
import eu.domibus.core.message.UserMessageHandlerService;
import eu.domibus.core.plugin.notification.AsyncNotificationConfigurationService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.plugin.notification.PluginAsyncNotificationListener;
import eu.domibus.core.plugin.notification.PluginEventNotifierProvider;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.notification.PluginAsyncNotificationConfiguration;
import eu.domibus.test.SoapMessageSecurityUtil;
import eu.domibus.test.common.SoapSampleUtil;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.Queue;
import jakarta.jms.TransactionRolledBackException;
import jakarta.xml.soap.SOAPMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.JmsException;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_ENABLED;
import static eu.domibus.test.common.BackendConnectorMock.BACKEND_CONNECTOR_NAME;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * Exercises the incoming MSH entry point, its real database transaction and asynchronous notification publication.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class IncomingMessageJmsRecoveryIT extends AbstractJmsRecoveryIT {

    @Autowired
    private MSHWebservice mshWebservice;

    @Autowired
    private UserMessageHandlerService userMessageHandlerService;

    @Autowired
    private ReceiptDao receiptDao;

    @Autowired
    @Qualifier("backendNotificationService")
    private BackendNotificationService backendNotificationService;

    @Autowired
    private AsyncNotificationConfigurationService asyncNotificationConfigurationService;

    @Autowired
    private PluginEventNotifierProvider pluginEventNotifierProvider;

    @Autowired
    private AuthUtils authUtils;

    @Autowired
    private JmsUtil jmsUtil;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @Autowired
    private SoapMessageSecurityUtil soapMessageSecurityUtil;

    @Autowired
    private MessageUtil messageUtil;

    @Autowired
    @Qualifier("jmsSender")
    private JmsTemplate jmsTemplate;

    private JmsRecoveryBrokerFaults jmsRecoveryBrokerFaults;

    private PluginAsyncNotificationConfiguration pluginAsyncNotificationConfiguration;

    private Object originalBackendNotificationService;

    private Object originalAsyncNotificationConfigurations;

    private BackendConnector<?, ?> originalBackendConnector;

    private LegConfiguration legConfiguration;

    private Boolean originalAsyncNotification;

    private String messageId;

    private String queueName;

    @BeforeEach
    void prepareIncomingNotification() throws Exception {
        uploadPMode();
        legConfiguration = pModeProvider.getLegConfigurationByName("pushTestcase1tc1Action");
        originalAsyncNotification = legConfiguration.isAsyncNotification();
        legConfiguration.setAsyncNotification(true);
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
        messageId = UUID.randomUUID() + "@incoming-recovery.domibus.eu";
        queueName = "domibus.jms.recovery.incoming.it." + UUID.randomUUID();
        Queue queue = createRecoveryQueue(queueName);
        pluginAsyncNotificationConfiguration = new PluginAsyncNotificationConfiguration(backendConnectorMock, queue);
        originalBackendConnector = backendConnectorProvider.getBackendConnector(BACKEND_CONNECTOR_NAME);
        when(backendConnectorProvider.getBackendConnector(BACKEND_CONNECTOR_NAME)).thenReturn(backendConnectorMock);

        // The shared IT context forces synchronous callbacks. Use production notification delivery for this receiver.
        originalBackendNotificationService = ReflectionTestUtils.getField(userMessageHandlerService, "backendNotificationService");
        ReflectionTestUtils.setField(userMessageHandlerService, "backendNotificationService", backendNotificationService);
        originalAsyncNotificationConfigurations = ReflectionTestUtils.getField(asyncNotificationConfigurationService, "asyncNotificationConfigurations");
        ReflectionTestUtils.setField(asyncNotificationConfigurationService, "asyncNotificationConfigurations", List.of(pluginAsyncNotificationConfiguration));
        backendConnectorMock.clear();
        jmsRecoveryBrokerFaults = new JmsRecoveryBrokerFaults(jmsTemplate);
    }

    @AfterEach
    void restoreIncomingNotification() {
        try {
            if (jmsRecoveryBrokerFaults != null) {
                jmsRecoveryBrokerFaults.close();
                while (jmsRecoveryBrokerFaults.receive(queueName) != null) {
                    // The isolated queue has no running application listener.
                }
            }
        } finally {
            if (originalBackendNotificationService != null) {
                ReflectionTestUtils.setField(userMessageHandlerService, "backendNotificationService", originalBackendNotificationService);
            }
            if (originalAsyncNotificationConfigurations != null) {
                ReflectionTestUtils.setField(asyncNotificationConfigurationService, "asyncNotificationConfigurations", originalAsyncNotificationConfigurations);
            }
            if (legConfiguration != null) {
                legConfiguration.setAsyncNotification(originalAsyncNotification);
            }
            doReturn(originalBackendConnector).when(backendConnectorProvider).getBackendConnector(BACKEND_CONNECTOR_NAME);
            backendConnectorMock.clear();
            if (messageId != null) {
                itTestsService.deleteAllMessages(messageId);
            }
        }
    }

    @Test
    void returnsReceiptForCommittedIncomingMessageAndRecoversItsBackendNotification() throws Exception {
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            assertCommittedReceivedMessage();
            throw new TransactionRolledBackException("Injected local JMS commit failure after incoming message persistence");
        });

        SOAPMessage response = receiveMessage();

        Ebms3SignalMessage signalMessage = messageUtil.getMessagingWithDom(response).getSignalMessage();
        assertNotNull(signalMessage.getReceipt());
        assertEquals(messageId, signalMessage.getMessageInfo().getRefToMessageId());
        assertCommittedReceivedMessage();
        assertEquals(1, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
        assertNull(backendConnectorMock.getDeliverMessageEvent());

        List<Long> batchIds = findDueRecoveryBatchIds();
        assertEquals(1, batchIds.size());
        JmsRecoveryBatch batch = readRecoveryBatch(batchIds.get(0));
        assertEquals(messageId, batch.getMessageId());
        List<JmsMessageSnapshot> snapshots = jmsRecoveryPersistenceService.deserializeSnapshots(batch);
        assertEquals(1, snapshots.size());
        assertEquals(queueName, snapshots.get(0).destination());
        assertEquals(NotificationType.MESSAGE_RECEIVED.name(), snapshots.get(0).properties().get(MessageConstants.NOTIFICATION_TYPE));

        jmsRecoveryBrokerFaults.setBeforeCommit(() -> { });
        jmsRecoveryBatchProcessor.recoverPendingBatches(domainContextProvider.getCurrentDomain());

        assertNull(readRecoveryBatch(batch.getEntityId()));
        Message notification = jmsRecoveryBrokerFaults.receive(queueName);
        assertNotNull(notification);
        assertEquals(messageId, notification.getStringProperty(MessageConstants.MESSAGE_ID));
        assertEquals(NotificationType.MESSAGE_RECEIVED.name(), notification.getStringProperty(MessageConstants.NOTIFICATION_TYPE));
        PluginAsyncNotificationListener pluginAsyncNotificationListener = new PluginAsyncNotificationListener(
                domainContextProvider, pluginAsyncNotificationConfiguration, pluginEventNotifierProvider, authUtils, objectMapper, jmsUtil);
        pluginAsyncNotificationListener.onMessage(notification);
        assertNotNull(backendConnectorMock.getDeliverMessageEvent());
        assertEquals(messageId, backendConnectorMock.getDeliverMessageEvent().getMessageId());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    @Test
    void disabledRecoveryPreservesTheOriginalFailureAfterIncomingMessageCommit() {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
        jmsRecoveryBrokerFaults.setBeforeCommit(() -> {
            throw new TransactionRolledBackException("Injected local JMS commit failure with recovery disabled");
        });

        assertThrows(SynchedLocalTransactionFailedException.class, this::receiveMessage);

        assertCommittedReceivedMessage();
        assertTrue(findDueRecoveryBatchIds().isEmpty());
        assertNull(jmsRecoveryBrokerFaults.receive(queueName));
    }

    @Test
    void notificationSendFailureRollsBackIncomingMessageWithoutSchedulingRecovery() {
        jmsRecoveryBrokerFaults.setBeforeSend(() -> {
            throw new JMSException("Injected notification send failure before database commit");
        });

        assertThrows(JmsException.class, this::receiveMessage);

        inRecoveryTransaction(() -> {
            assertNull(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING));
            assertNull(userMessageLogDao.findByMessageId(messageId));
            return null;
        });
        assertEquals(0, jmsRecoveryBrokerFaults.getCommitAttempts());
        assertTrue(findDueRecoveryBatchIds().isEmpty());
        assertFalse(jmsRecoveryCapture.isCaptureScopeOpen());
    }

    private SOAPMessage receiveMessage() throws Exception {
        SOAPMessage request = soapSampleUtil.createSOAPMessage("SOAPMessage2.xml", messageId);
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(request);
        // ITTestsService.receiveMessage starts an outer transaction, which would hide the production commit boundary.
        return mshWebservice.invoke(request);
    }

    private void assertCommittedReceivedMessage() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(platformTransactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transactionTemplate.executeWithoutResult(status -> {
            UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId);
            assertNotNull(userMessageLog);
            assertEquals(MessageStatus.RECEIVED, userMessageLog.getMessageStatus());
            assertEquals(MSHRole.RECEIVING, userMessageLog.getUserMessage().getMshRole().getRole());
            assertNotNull(em.find(UserMessageRaw.class, userMessageLog.getEntityId()));
            ReceiptEntity receiptEntity = receiptDao.findBySignalRefToMessageIdAndRole(messageId, MSHRole.SENDING);
            assertNotNull(receiptEntity);
            assertNotNull(receiptEntity.getRawXML());
        });
    }

    private List<Long> findDueRecoveryBatchIds() {
        return jmsRecoveryPersistenceService.findDueBatchIds(new Date(), new Date(0), 100);
    }
}
