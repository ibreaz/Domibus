package eu.domibus.plugin.jms;

import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.core.plugin.handler.MessageSubmitterImpl;
import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.messaging.DomibusStoppingException;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.SubmissionUtil;
import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.MapMessage;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Queue;
import jakarta.jms.Session;
import org.apache.activemq.RedeliveryPolicy;
import org.apache.activemq.broker.BrokerPlugin;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.Destination;
import org.apache.activemq.broker.region.policy.RedeliveryPolicyMap;
import org.apache.activemq.broker.scheduler.Job;
import org.apache.activemq.broker.scheduler.JobScheduler;
import org.apache.activemq.broker.util.RedeliveryPlugin;
import org.apache.activemq.command.ActiveMQMapMessage;
import org.apache.activemq.command.ActiveMQQueue;
import org.apache.activemq.openwire.OpenWireFormat;
import org.apache.activemq.util.ByteSequence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.springframework.jms.config.DefaultJmsListenerContainerFactory;
import org.springframework.jms.config.SimpleJmsListenerEndpoint;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Enumeration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;
import static eu.domibus.jms.spi.InternalJMSConstants.SEND_MESSAGE_QUEUE;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_REPLY;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_REPLY_ROUTING;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMS_BACKEND_MESSAGE_TYPE_PROPERTY_KEY;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_ID;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_TYPE_SUBMIT;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_TYPE_SUBMIT_RESPONSE;
import static eu.domibus.plugin.jms.JMSMessageConstants.PASSWORD;
import static eu.domibus.plugin.jms.JMSMessageConstants.USERNAME;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * Verifies shutdown rejection and subsequent redelivery through the real plugin, submission service and shared broker.
 * Only the submission shutdown state and owned listener are restarted; the shared application stays available.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JMSPluginShutdownIT extends AbstractJMSPluginTestIT {

    @Autowired
    private Environment environment;

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private JMSMessageTransformer jmsMessageTransformer;

    @Autowired
    private JMSPluginReceivingListener jmsPluginReceivingListener;

    @Autowired
    @Qualifier("backendJmsListenerContainerFactory")
    private DefaultJmsListenerContainerFactory defaultJmsListenerContainerFactory;

    @Autowired
    @Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY)
    private ConnectionFactory connectionFactory;

    @Autowired
    @Qualifier(SEND_MESSAGE_QUEUE)
    private Queue sendMessageQueue;

    @Autowired
    private BrokerService brokerService;

    private final CountDownLatch rejectedDelivery = new CountDownLatch(1);

    private final AtomicReference<Throwable> listenerFailure = new AtomicReference<>();

    private final AtomicInteger deliveryAttempts = new AtomicInteger();

    private final AtomicInteger acceptedSubmissions = new AtomicInteger();

    private final AtomicBoolean acceptedRedelivery = new AtomicBoolean();

    private MessageSubmitterImpl messageSubmitterImpl;

    private DomibusShutdownService originalDomibusShutdownService;

    private DomibusShutdownService domibusShutdownService;

    private JMSPluginImpl jmsPluginImpl;

    private JMSPluginQueueService originalJmsPluginQueueService;

    private ActiveMQQueue inputQueue;

    private ActiveMQQueue replyQueue;

    private Destination inputDestination;

    private Destination replyDestination;

    private RedeliveryPolicyMap redeliveryPolicyMap;

    private RedeliveryPolicy redeliveryPolicy;

    private DefaultMessageListenerContainer defaultMessageListenerContainer;

    private String messageId;

    private AuthenticationEntity authenticationEntity;

    private String pluginPassword;

    @BeforeEach
    void prepareOwnedListener() throws Exception {
        uploadPMode();
        String userId = UUID.randomUUID().toString();
        String pluginUserName = "jms-shutdown-" + userId;
        pluginPassword = "Shutdown!1" + userId.substring(0, 16);
        authenticationEntity = itTestsService.createPluginUser(AuthRole.ROLE_ADMIN, pluginUserName, pluginPassword);
        messageSubmitterImpl = AopTestUtils.getUltimateTargetObject(messageSubmitter);
        originalDomibusShutdownService = (DomibusShutdownService) ReflectionTestUtils.getField(
                messageSubmitterImpl, "domibusShutdownService");
        domibusShutdownService = new DomibusShutdownService(environment);
        ReflectionTestUtils.setField(messageSubmitterImpl, "domibusShutdownService", domibusShutdownService);

        String queuePrefix = "domibus.jms.plugin.shutdown.it." + UUID.randomUUID();
        inputQueue = new ActiveMQQueue(queuePrefix + ".in");
        replyQueue = new ActiveMQQueue(queuePrefix + ".reply");
        // The application user can use existing queues but cannot create them.
        inputDestination = brokerService.getDestination(inputQueue);
        replyDestination = brokerService.getDestination(replyQueue);
        configureOwnedQueueRedelivery();
        jmsPluginImpl = AopTestUtils.getUltimateTargetObject(jmsPlugin);
        originalJmsPluginQueueService = (JMSPluginQueueService) ReflectionTestUtils.getField(
                jmsPluginImpl, "jmsPluginQueueService");
        JMSPluginQueueService jmsPluginQueueService = mock(JMSPluginQueueService.class,
                delegatesTo(originalJmsPluginQueueService));
        // Queue properties are read-only. Redirect only this submission's reply while keeping real JMS publication.
        doReturn(replyQueue.getPhysicalName()).when(jmsPluginQueueService).getJMSQueue(
                argThat(queueContext -> messageId != null && messageId.equals(queueContext.getMessageId())),
                eq(JMSPLUGIN_QUEUE_REPLY), eq(JMSPLUGIN_QUEUE_REPLY_ROUTING));
        ReflectionTestUtils.setField(jmsPluginImpl, "jmsPluginQueueService", jmsPluginQueueService);
    }

    @AfterEach
    void restoreSharedServices() throws Exception {
        try {
            shutdownOwnedListener();
        } finally {
            if (originalDomibusShutdownService != null) {
                ReflectionTestUtils.setField(messageSubmitterImpl, "domibusShutdownService", originalDomibusShutdownService);
            }
            if (originalJmsPluginQueueService != null) {
                ReflectionTestUtils.setField(jmsPluginImpl, "jmsPluginQueueService", originalJmsPluginQueueService);
            }
            try {
                if (messageId != null) {
                    while (receiveScheduledMessage() != null) {
                        // Remove only this submission's dispatch work before deleting its database record.
                    }
                    itTestsService.deleteAllMessages(messageId);
                }
            } finally {
                try {
                    if (authenticationEntity != null) {
                        itTestsService.removePluginUser(authenticationEntity);
                    }
                } finally {
                    try {
                        removeOwnedScheduledRedeliveries();
                        removeOwnedQueue(inputQueue, inputDestination);
                        removeOwnedQueue(replyQueue, replyDestination);
                    } finally {
                        if (redeliveryPolicyMap != null) {
                            redeliveryPolicyMap.remove(inputQueue, redeliveryPolicy);
                        }
                    }
                }
            }
        }
    }

    @Test
    void rejectedSubmissionRollsBackWithoutErrorReplyAndIsAcceptedOnceAfterListenerRestart() throws Exception {
        Submission submission = submissionUtil.createSubmission();
        messageId = submission.getMessageId();
        ActiveMQMapMessage request = new ActiveMQMapMessage();
        jmsMessageTransformer.transformFromSubmission(submission, request);
        request.setStringProperty(JMS_BACKEND_MESSAGE_TYPE_PROPERTY_KEY, MESSAGE_TYPE_SUBMIT);
        request.setStringProperty(USERNAME, authenticationEntity.getUserName());
        request.setStringProperty(PASSWORD, pluginPassword);
        byte[] originalPayload = request.getBytes("payload_1");
        assertNotNull(originalPayload, "The request must carry its durable payload in the JMS message");
        assertTrue(domibusShutdownService.beginShutdown());
        startOwnedListener();

        JmsTemplate jmsTemplate = new JmsTemplate(connectionFactory);
        jmsTemplate.send(inputQueue, session -> request);

        boolean rejected = rejectedDelivery.await(10, TimeUnit.SECONDS);
        assertTrue(rejected, "The real submission admission check must reject the first delivery");
        shutdownOwnedListener();
        DefaultJmsPluginException failure = assertInstanceOf(DefaultJmsPluginException.class, listenerFailure.get());
        assertInstanceOf(DomibusStoppingException.class, failure.getCause());
        UserMessage rejectedUserMessage = userMessageDao.findByMessageId(messageId);
        assertNull(rejectedUserMessage, "Rejected input must not create a database message");
        assertEquals(0, replyDestination.getDestinationStatistics().getEnqueues().getCount(),
                "Shutdown rejection must not become a permanent error reply");
        // Broker redelivery transfers rolled-back messages through its durable scheduler before returning them.
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() ->
                assertRetainedRequest(jmsTemplate, request.getJMSMessageID(), originalPayload));
        long dequeuesBeforeAcceptance = inputDestination.getDestinationStatistics().getDequeues().getCount();

        // A new admission service represents the accepting state after restart, without closing the shared context.
        domibusShutdownService = new DomibusShutdownService(environment);
        ReflectionTestUtils.setField(messageSubmitterImpl, "domibusShutdownService", domibusShutdownService);
        listenerFailure.set(null);
        startOwnedListener();

        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            assertEquals(1, acceptedSubmissions.get());
            assertEquals(dequeuesBeforeAcceptance + 1, inputDestination.getDestinationStatistics().getDequeues().getCount());
            assertEquals(0, inputDestination.getDestinationStatistics().getMessages().getCount());
        });
        shutdownOwnedListener();
        assertNull(listenerFailure.get(), "Redelivery must complete without another listener failure");
        assertEquals(2, deliveryAttempts.get());
        assertEquals(1, acceptedSubmissions.get());
        assertTrue(acceptedRedelivery.get(), "The accepted request must be the broker's redelivery");
        UserMessage acceptedUserMessage = userMessageDao.findByMessageId(messageId);
        assertNotNull(acceptedUserMessage);

        jmsTemplate.setReceiveTimeout(1000);
        Message reply = jmsTemplate.receive(replyQueue);
        assertNotNull(reply, "Successful redelivery must produce a submit response");
        assertEquals(MESSAGE_TYPE_SUBMIT_RESPONSE, reply.getStringProperty(JMS_BACKEND_MESSAGE_TYPE_PROPERTY_KEY));
        assertEquals(messageId, reply.getStringProperty(MESSAGE_ID));
        assertNull(reply.getStringProperty("ErrorMessage"));
        assertEquals(1, replyDestination.getDestinationStatistics().getEnqueues().getCount());
        Message scheduledMessage = receiveScheduledMessage();
        assertNotNull(scheduledMessage, "Accepted redelivery must schedule dispatch");
        Message duplicateDispatch = receiveScheduledMessage();
        assertNull(duplicateDispatch, "Redelivery must schedule the submission only once");
    }

    private void startOwnedListener() {
        SimpleJmsListenerEndpoint endpoint = new SimpleJmsListenerEndpoint();
        endpoint.setId(inputQueue.getPhysicalName());
        endpoint.setDestination(inputQueue.getPhysicalName());
        endpoint.setMessageListener(this::receiveSubmission);
        defaultMessageListenerContainer = defaultJmsListenerContainerFactory.createListenerContainer(endpoint);
        defaultMessageListenerContainer.setConcurrency("1");
        defaultMessageListenerContainer.setAutoStartup(false);
        defaultMessageListenerContainer.setReceiveTimeout(100);
        defaultMessageListenerContainer.setErrorHandler(failure -> {
            listenerFailure.compareAndSet(null, failure);
            // DMLC has rolled back before invoking this handler; stop intake before another attempt.
            defaultMessageListenerContainer.stop();
            rejectedDelivery.countDown();
        });
        defaultMessageListenerContainer.afterPropertiesSet();
        defaultMessageListenerContainer.start();
    }

    private void configureOwnedQueueRedelivery() {
        for (BrokerPlugin brokerPlugin : brokerService.getPlugins()) {
            if (brokerPlugin instanceof RedeliveryPlugin redeliveryPlugin) {
                redeliveryPolicyMap = redeliveryPlugin.getRedeliveryPolicyMap();
                redeliveryPolicy = redeliveryPolicyMap.getEntryFor(inputQueue).copy();
                // Keep the real broker retry path, shortening its delay only for this test's unique input queue.
                redeliveryPolicy.setInitialRedeliveryDelay(1000);
                redeliveryPolicy.setRedeliveryDelay(1000);
                redeliveryPolicyMap.put(inputQueue, redeliveryPolicy);
                return;
            }
        }
        fail("The shared broker must use its production redelivery plugin");
    }

    private void removeOwnedScheduledRedeliveries() throws Exception {
        if (inputQueue == null) {
            return;
        }
        JobScheduler jobScheduler = brokerService.getJobSchedulerStore().getJobScheduler("JMS");
        OpenWireFormat openWireFormat = new OpenWireFormat();
        openWireFormat.setVersion(brokerService.getStoreOpenWireVersion());
        for (Job job : jobScheduler.getAllJobs()) {
            ByteSequence payload = new ByteSequence(job.getPayload());
            org.apache.activemq.command.Message scheduledMessage =
                    (org.apache.activemq.command.Message) openWireFormat.unmarshal(payload);
            if (inputQueue.equals(scheduledMessage.getDestination())) {
                jobScheduler.remove(job.getJobId());
            }
        }
    }

    private void receiveSubmission(Message message) {
        deliveryAttempts.incrementAndGet();
        // Let the receiving listener authenticate the JMS credentials and select the user's domain.
        domainContextProvider.clearCurrentDomain();
        SecurityContextHolder.clearContext();
        try {
            boolean redelivered = message.getJMSRedelivered();
            jmsPluginReceivingListener.receiveMessage((MapMessage) message);
            acceptedRedelivery.set(redelivered);
            acceptedSubmissions.incrementAndGet();
        } catch (JMSException ex) {
            throw new DefaultJmsPluginException("Could not inspect the test submission's delivery state", ex);
        } finally {
            domainContextProvider.clearCurrentDomain();
            SecurityContextHolder.clearContext();
        }
    }

    private void assertRetainedRequest(JmsTemplate jmsTemplate, String jmsMessageId, byte[] originalPayload) {
        jmsTemplate.browse(inputQueue, (session, browser) -> {
            Enumeration<?> retainedMessages = browser.getEnumeration();
            assertTrue(retainedMessages.hasMoreElements(), "Rolled-back input must remain on the broker");
            MapMessage retainedRequest = (MapMessage) retainedMessages.nextElement();
            assertEquals(jmsMessageId, retainedRequest.getJMSMessageID());
            assertEquals(messageId, retainedRequest.getStringProperty(MESSAGE_ID));
            assertEquals(DeliveryMode.PERSISTENT, retainedRequest.getJMSDeliveryMode());
            assertArrayEquals(originalPayload, retainedRequest.getBytes("payload_1"));
            assertFalse(retainedMessages.hasMoreElements(), "Rollback must retain exactly one request");
            return null;
        });
    }

    private void shutdownOwnedListener() throws Exception {
        if (defaultMessageListenerContainer == null) {
            return;
        }
        FutureTask<Void> listenerShutdown = new FutureTask<>(defaultMessageListenerContainer::shutdown, null);
        Thread cleanupThread = new Thread(listenerShutdown, "jms-plugin-shutdown-it-cleanup");
        cleanupThread.setDaemon(true);
        cleanupThread.start();
        listenerShutdown.get(5, TimeUnit.SECONDS);
        defaultMessageListenerContainer = null;
        await().atMost(5, TimeUnit.SECONDS).until(() -> inputDestination.getConsumers().isEmpty());
    }

    private void removeOwnedQueue(ActiveMQQueue queue, Destination destination) throws Exception {
        if (destination != null) {
            await().atMost(5, TimeUnit.SECONDS).until(() -> destination.getConsumers().isEmpty());
            brokerService.removeDestination(queue);
        }
    }

    private Message receiveScheduledMessage() throws JMSException {
        String selector = MessageConstants.MESSAGE_ID + "='" + messageId + "'";
        try (Connection connection = connectionFactory.createConnection();
             Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
             MessageConsumer consumer = session.createConsumer(sendMessageQueue, selector)) {
            connection.start();
            return consumer.receive(100);
        }
    }
}
