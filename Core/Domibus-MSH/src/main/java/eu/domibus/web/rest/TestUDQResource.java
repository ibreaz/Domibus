package eu.domibus.web.rest;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.jms.support.destination.JndiDestinationResolver;
import org.springframework.scheduling.SchedulingTaskExecutor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.jms.ConnectionFactory;
import javax.jms.Message;
import javax.jms.MessageListener;
import javax.jms.TextMessage;

import static eu.domibus.common.DomibusJMSConstants.DOMIBUS_JMS_CONNECTION_FACTORY;
import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_TASK_EXECUTOR_BEAN_NAME;

/**
 * External REST resource for testUDQ endpoint.
 */
@RestController
@RequestMapping("/testUDQ")
public class TestUDQResource {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TestUDQResource.class);

    @Autowired
    protected JMSManager jmsManager;

    @Autowired
    @Qualifier(DOMIBUS_JMS_CONNECTION_FACTORY)
    protected ConnectionFactory connectionFactory;

    @Autowired(required = false)
    @Qualifier("internalDestinationResolver")
    protected JndiDestinationResolver internalDestinationResolver;

    @Autowired
    @Qualifier(DOMIBUS_TASK_EXECUTOR_BEAN_NAME)
    protected SchedulingTaskExecutor schedulingTaskExecutor;

    private DefaultMessageListenerContainer container;

    @PostConstruct
    public void init() {
        synchronized (this) {
            if (container == null) {
                LOG.warn("Creating test consumers for DomibusUDQPOCQueue at startup");
                try {
                    container = new DefaultMessageListenerContainer();
                    container.setConnectionFactory(connectionFactory);
                    container.setDestinationName("jms/domibus.udq.poc.queue");
                    if (internalDestinationResolver != null) {
                        container.setDestinationResolver(internalDestinationResolver);
                    }
                    container.setMessageListener(new MessageListener() {
                        @Override
                        public void onMessage(Message message) {
                            String messageContent = "";
                            try {
                                if (message instanceof TextMessage) {
                                    messageContent = ((TextMessage) message).getText();
                                } else {
                                    messageContent = message.getJMSMessageID();
                                }
                            } catch (Exception e) {
                                LOG.warn("Could not extract message info", e);
                            }
                            LOG.warn("Started consuming message: [{}]", messageContent);
                            try {
                                Thread.sleep(5000);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            LOG.warn("End consuming message: [{}]", messageContent);
                        }
                    });
                    container.setConcurrency("5-10");
                    container.setSessionTransacted(true);
                    container.setTaskExecutor(schedulingTaskExecutor);
                    container.setCacheLevel(DefaultMessageListenerContainer.CACHE_CONNECTION);
                    container.afterPropertiesSet();
                    container.start();
                    LOG.warn("Test consumers for DomibusUDQPOCQueue started successfully");
                } catch (Exception e) {
                    LOG.warn("Could not start test consumers for DomibusUDQPOCQueue. This is expected if the queue is not configured in this environment.", e);
                }
            }
        }
    }

    @PreDestroy
    public void destroy() {
        if (container != null) {
            LOG.info("Shutting down test consumers for DomibusUDQPOCQueue");
            container.shutdown();
        }
    }

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String testUDQ() {
        LOG.warn("testUDQ endpoint called.");

        LOG.warn("Producing 100 messages for DomibusUDQPOCQueue");
        for (int i = 0; i < 100; i++) {
            JmsMessage message = new JmsMessage();
            message.setContent("Test message " + i);
            jmsManager.sendMessageToQueue(message, "jms/domibus.udq.poc.queue");
        }

        return "testUDQ endpoint called successfully. 1000 messages produced.\n";
    }
}
