package eu.domibus.ext.services;

import eu.domibus.ext.domain.JmsMessageDTO;
import eu.domibus.messaging.MessageNotFoundException;
import org.springframework.jms.core.JmsOperations;

import jakarta.jms.Queue;
import java.util.Collection;

/**
 * Responsible for JMS operations like sending messages to queues or topics
 * <p>
 * Queue sends participate in JMS recovery only inside an enabled core recovery scope.
 * Recovery with a custom sender requires a singleton Spring {@link org.springframework.jms.core.JmsTemplate}
 * bean with transacted sessions. Queue objects are recovered through registered singleton beans;
 * only the default Tomcat sender can fall back to a physical queue name when no bean matches.
 * Keep sender and Queue bean names available while recovery is pending. Unsupported senders still send normally,
 * but disable recovery for that capture scope with a diagnostic log.
 * Recovery is at-least-once, so consumers must tolerate duplicate notifications.
 *
 * @author Cosmin Baciu
 * @since 4.0
 */
public interface JMSExtService {

    /**
     * Sends a message to a specific queue
     *
     * @param message     The message to be sent
     * @param destination The JMS destination
     */
    void sendMessageToQueue(JmsMessageDTO message, String destination);

    /**
     * Sends a message to a specific queue
     *
     * @param message     The message to be sent
     * @param destination The JMS destination
     */
    void sendMessageToQueue(JmsMessageDTO message, Queue destination);

    /**
     * Sends a Map message to a specific queue
     *
     * @param message     The message to be sent
     * @param destination The JMS destination
     */
    void sendMapMessageToQueue(JmsMessageDTO message, String destination);

    /**
     * Sends a Map message to a specific queue
     *
     * @param message       The message to be sent
     * @param destination   The JMS destination
     * @param jmsOperations the JMS operations to be used for sending
     */
    void sendMapMessageToQueue(JmsMessageDTO message, String destination, JmsOperations jmsOperations);

    /**
     * Sends a Map message to a specific queue
     *
     * @param message     The message to be sent
     * @param destination The JMS destination
     */
    void sendMapMessageToQueue(JmsMessageDTO message, Queue destination);

    /**
     * Sends a Map message to a specific queue
     *
     * @param message       The message to be sent
     * @param destination   The JMS destination
     * @param jmsOperations the JMS operations to be used for sending
     */
    void sendMapMessageToQueue(JmsMessageDTO message, Queue destination, JmsOperations jmsOperations);


    /**
     * Lists all messages pending for download by the backend
     *
     * @return a collection of messageIds pending for download
     */
    Collection<String> listPendingMessages(String queueName);

    /**
     * Removes the message with the corresponding id from the pending received messages
     *
     * @param messageId id of the message to be removed
     * @throws MessageNotFoundException if the message is not pending
     */
    void removeFromPending(String queueName, String messageId) throws MessageNotFoundException;
}
