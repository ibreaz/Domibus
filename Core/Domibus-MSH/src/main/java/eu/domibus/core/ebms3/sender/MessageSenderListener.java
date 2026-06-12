package eu.domibus.core.ebms3.sender;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.Queue;
import javax.persistence.EntityExistsException;

import static eu.domibus.jms.spi.InternalJMSConstants.SEND_MESSAGE_QUEUE;


/**
 * This class is responsible for the handling of outgoing messages.
 *
 * @author Christian Koch, Stefan Mueller
 * @author Cosmin Baciu
 * @since 3.0
 */
@Service
public class MessageSenderListener extends AbstractMessageSenderListener {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSenderListener.class);

    @Autowired
    @Qualifier("messageSenderErrorHandler")
    protected MessageSenderErrorHandler messageSenderErrorHandler;

    @Autowired
    private JMSManager jmsManager;

    @Autowired
    @Qualifier(SEND_MESSAGE_QUEUE)
    private Queue sendMessageQueue;

    /**
     * Method called when dealing with outgoing messages
     * There is a timeout configured on the dispatch queue by the domibus property domibus.dispatcher.timeout=300
     * @param message the message to send
     */
    @Override
    @Timer(clazz = MessageSenderListener.class,value="onMessage")
    @Counter(clazz = MessageSenderListener.class,value="onMessage")
    public void onMessage(final Message message) {
        // TODO IB here are the messages for sending received from queue and sent
        try {
            // String messageId = message.getStringProperty(MessageConstants.MESSAGE_ID);
            String jmsCorrelationID = message.getJMSCorrelationID();
            LOG.warn("IMPORTANT:2 Processing message with JMSCorrelationID [{}]", jmsCorrelationID);
            Thread.sleep(10000);
        } catch (JMSException e) {
            LOG.error("Error while retrieving message id", e);
        } catch (InterruptedException e) {
            LOG.error("Error while sleeping thread", e);
            Thread.currentThread().interrupt();
        }

        // Get and log the number of items in the queue
        long queueSize = jmsManager.getDestinationSize(SEND_MESSAGE_QUEUE);
        LOG.warn("IMPORTANT:3 Number of items in the send message queue: [{}]", queueSize);
        LOG.debug("Processing message [{}]", message);
        try {
            super.onMessage(message);
        } catch (EntityExistsException e) {
            LOG.warn("Message already sent", e);
        } catch (Throwable t) {
            messageSenderErrorHandler.handleError(t);
        }
    }

    @Override
    public void sendUserMessage(String messageId, Long messageEntityId, int retryCount) {
        super.messageSenderService.sendUserMessage(messageId, messageEntityId, retryCount);
    }

    public DomibusLogger getLogger() {
        return LOG;
    }
}
