package eu.domibus.core.message.retention;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.UserMessageLogDto;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.messaging.MessageConstants;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.Message;
import jakarta.jms.Queue;
import org.aopalliance.intercept.MethodInterceptor;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Verifies that retention commits its accepted deletion and notifications before leaving later batches for another run.
 * Deletion uses the shared Spring transactions and database; scheduling publishes to an owned broker queue.
 * Retention's shutdown flag and destination are restored without stopping the shared application.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class MessageRetentionShutdownIT extends AbstractTomcatTestIT {

    @Autowired
    private MessageRetentionDefaultService messageRetentionDefaultService;

    @Autowired
    private BackendNotificationService backendNotificationService;

    @Autowired
    private Environment environment;

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    @Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY)
    private ConnectionFactory connectionFactory;

    @Autowired
    private BrokerService brokerService;

    private final List<String> messageIds = new ArrayList<>();

    private DomibusShutdownService domibusShutdownService;

    private DomibusShutdownService originalDomibusShutdownService;

    private Object retentionTarget;

    private Advisor notificationAdvisor;

    private Advisor publicationAdvisor;

    private Queue originalRetentionMessageQueue;

    private ActiveMQQueue activeMQQueue;

    @BeforeEach
    void prepareRetention() throws Exception {
        uploadPMode(null, "dataset/pmode/PModeTemplate_retention.xml", null);
        when(backendConnectorProvider.getBackendConnector(anyString())).thenReturn(backendConnectorMock);
        retentionTarget = AopTestUtils.getUltimateTargetObject(messageRetentionDefaultService);
        originalDomibusShutdownService = (DomibusShutdownService) ReflectionTestUtils.getField(retentionTarget, "domibusShutdownService");
        domibusShutdownService = new DomibusShutdownService(environment);
        ReflectionTestUtils.setField(retentionTarget, "domibusShutdownService", domibusShutdownService);
    }

    @AfterEach
    void restoreRetention() throws Exception {
        if (publicationAdvisor != null) {
            Advised advised = assertInstanceOf(Advised.class, jmsManager);
            assertTrue(advised.removeAdvisor(publicationAdvisor));
        }
        if (notificationAdvisor != null) {
            Advised advised = assertInstanceOf(Advised.class, backendNotificationService);
            assertTrue(advised.removeAdvisor(notificationAdvisor));
        }
        if (originalDomibusShutdownService != null) {
            ReflectionTestUtils.setField(retentionTarget, "domibusShutdownService", originalDomibusShutdownService);
        }
        if (originalRetentionMessageQueue != null) {
            ReflectionTestUtils.setField(retentionTarget, "retentionMessageQueue", originalRetentionMessageQueue);
        }
        try {
            if (activeMQQueue != null) {
                brokerService.removeDestination(activeMQQueue);
            }
        } finally {
            String[] messagesToDelete = messageIds.toArray(String[]::new);
            itTestsService.deleteAllMessages(messagesToDelete);
        }
    }

    @Test
    void commitsTheCurrentBatchAndLeavesLaterMessagesForAnotherRun() throws Exception {
        UserMessageLogDto first = createMessage();
        UserMessageLogDto second = createMessage();
        List<UserMessageLogDto> messages = List.of(first, second);
        AtomicBoolean notificationCompleted = new AtomicBoolean();
        Thread testThread = Thread.currentThread();
        notificationAdvisor = new DefaultPointcutAdvisor((MethodInterceptor) invocation -> {
            if (Thread.currentThread() == testThread && "notifyMessageBatchDeleted".equals(invocation.getMethod().getName())
                    && !notificationCompleted.get()) {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                assertTrue(domibusShutdownService.beginShutdown());
                Object result = invocation.proceed();
                notificationCompleted.set(true);
                return result;
            }
            return invocation.proceed();
        });
        Advised advised = assertInstanceOf(Advised.class, backendNotificationService);
        advised.addAdvisor(0, notificationAdvisor);

        messageRetentionDefaultService.deleteMessages(messages, 1);

        assertTrue(notificationCompleted.get(), "The accepted batch must finish notification during shutdown");
        assertNull(userMessageLogDao.findByEntityId(first.getEntityId()), "The accepted deletion must commit");
        assertNotNull(userMessageLogDao.findByEntityId(second.getEntityId()), "The next batch must remain pending");

        // A later run can select the remaining database row; no in-memory cursor is required for recovery.
        DomibusShutdownService runningService = new DomibusShutdownService(environment);
        ReflectionTestUtils.setField(retentionTarget, "domibusShutdownService", runningService);
        List<UserMessageLogDto> pendingMessages = List.of(second);
        messageRetentionDefaultService.deleteMessages(pendingMessages, 1);

        assertNull(userMessageLogDao.findByEntityId(second.getEntityId()));
    }

    @Test
    void publishesTheCurrentRetentionMessageAndLeavesLaterMessagesForAnotherRun() throws Exception {
        UserMessageLogDto first = createMessage();
        UserMessageLogDto second = createMessage();
        List<UserMessageLogDto> messages = List.of(first, second);
        String queueName = "domibus.jms.shutdown.it." + UUID.randomUUID();
        activeMQQueue = new ActiveMQQueue(queueName);
        brokerService.getDestination(activeMQQueue);
        originalRetentionMessageQueue = (Queue) ReflectionTestUtils.getField(retentionTarget, "retentionMessageQueue");
        ReflectionTestUtils.setField(retentionTarget, "retentionMessageQueue", activeMQQueue);
        JmsTemplate jmsTemplate = new JmsTemplate(connectionFactory);
        jmsTemplate.setReceiveTimeout(200);

        // Signal shutdown only after the first real publication returns, before the next loop iteration.
        AtomicBoolean publicationCompleted = new AtomicBoolean();
        publicationAdvisor = new DefaultPointcutAdvisor((MethodInterceptor) invocation -> {
            Object result = invocation.proceed();
            Object[] arguments = invocation.getArguments();
            if ("sendMessageToQueue".equals(invocation.getMethod().getName())
                    && arguments.length == 2 && activeMQQueue.equals(arguments[1])
                    && arguments[0] instanceof JmsMessage jmsMessage
                    && first.getMessageId().equals(jmsMessage.getProperty(MessageConstants.MESSAGE_ID))
                    && publicationCompleted.compareAndSet(false, true)) {
                boolean shutdownStarted = domibusShutdownService.beginShutdown();
                assertTrue(shutdownStarted);
            }
            return result;
        });
        Advised advised = assertInstanceOf(Advised.class, jmsManager);
        advised.addAdvisor(0, publicationAdvisor);

        messageRetentionDefaultService.scheduleDeleteMessagesByMessageLog(messages);

        assertTrue(publicationCompleted.get(), "Shutdown must start after the first broker publication");
        Message firstDeletion = jmsTemplate.receive(activeMQQueue);
        assertNotNull(firstDeletion);
        assertEquals(first.getMessageId(), firstDeletion.getStringProperty(MessageConstants.MESSAGE_ID));
        assertEquals(MSHRole.SENDING.name(), firstDeletion.getStringProperty(MessageConstants.MSH_ROLE));
        assertEquals(MessageDeleteType.SINGLE.name(), firstDeletion.getStringProperty(MessageRetentionDefaultService.DELETE_TYPE));
        Message laterDeletion = jmsTemplate.receive(activeMQQueue);
        assertNull(laterDeletion, "Shutdown must leave the second message unscheduled");
        UserMessageLog pendingMessage = userMessageLogDao.findByEntityId(second.getEntityId());
        assertNotNull(pendingMessage, "The unscheduled message must remain selectable");

        DomibusShutdownService runningService = new DomibusShutdownService(environment);
        ReflectionTestUtils.setField(retentionTarget, "domibusShutdownService", runningService);
        List<UserMessageLogDto> pendingMessages = List.of(second);
        messageRetentionDefaultService.scheduleDeleteMessagesByMessageLog(pendingMessages);

        Message resumedDeletion = jmsTemplate.receive(activeMQQueue);
        assertNotNull(resumedDeletion, "A later retention run must publish the pending deletion");
        assertEquals(second.getMessageId(), resumedDeletion.getStringProperty(MessageConstants.MESSAGE_ID));
        Message extraDeletion = jmsTemplate.receive(activeMQQueue);
        assertNull(extraDeletion);
    }

    private UserMessageLogDto createMessage() throws Exception {
        String messageId = UUID.randomUUID() + "@retention-shutdown.domibus.eu";
        messageIds.add(messageId);
        UserMessageLog userMessageLog = itTestsService.sendMessageWithStatus(MessageStatus.ACKNOWLEDGED, messageId);
        UserMessageLogDto message = new UserMessageLogDto(userMessageLog.getEntityId(), messageId, MSHRole.SENDING);
        message.setBackend(userMessageLog.getBackend());
        return message;
    }
}
