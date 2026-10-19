package eu.domibus.core.jms.recovery;

import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;
import org.springframework.jms.core.JmsTemplate;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Delegates to the embedded broker while allowing faults only on the calling test thread.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
final class JmsRecoveryBrokerFaults implements AutoCloseable {

    private final JmsTemplate jmsTemplate;

    private final ConnectionFactory originalConnectionFactory;

    private final ConnectionFactory connectionFactory;

    private final Thread testThread = Thread.currentThread();

    private ProviderAction beforeCommit = () -> { };

    private ProviderAction beforeSend = () -> { };

    private int commitAttempts;

    private int sendAttempts;

    JmsRecoveryBrokerFaults(JmsTemplate jmsTemplate) throws JMSException {
        this.jmsTemplate = jmsTemplate;
        originalConnectionFactory = jmsTemplate.getConnectionFactory();
        connectionFactory = mock(ConnectionFactory.class, delegatesTo(originalConnectionFactory));
        doAnswer(invocation -> {
            Connection connection = originalConnectionFactory.createConnection();
            return Thread.currentThread() == testThread ? wrapConnection(connection) : connection;
        }).when(connectionFactory).createConnection();
        jmsTemplate.setConnectionFactory(connectionFactory);
    }

    void setBeforeCommit(ProviderAction beforeCommit) {
        this.beforeCommit = beforeCommit;
    }

    void setBeforeSend(ProviderAction beforeSend) {
        this.beforeSend = beforeSend;
    }

    int getCommitAttempts() {
        return commitAttempts;
    }

    int getSendAttempts() {
        return sendAttempts;
    }

    ConnectionFactory getConnectionFactory() {
        return connectionFactory;
    }

    Message receive(String destination) {
        JmsTemplate receiver = new JmsTemplate(originalConnectionFactory);
        receiver.setReceiveTimeout(200);
        return receiver.receive(destination);
    }

    private Connection wrapConnection(Connection connection) throws JMSException {
        Connection wrappedConnection = mock(Connection.class, delegatesTo(connection));
        doAnswer(invocation -> wrapSession(connection.createSession(invocation.getArgument(0), invocation.getArgument(1))))
                .when(wrappedConnection).createSession(anyBoolean(), anyInt());
        return wrappedConnection;
    }

    private Session wrapSession(Session session) throws JMSException {
        Session wrappedSession = mock(Session.class, delegatesTo(session));
        doAnswer(invocation -> {
            commitAttempts++;
            beforeCommit.run();
            session.commit();
            return null;
        }).when(wrappedSession).commit();
        doAnswer(invocation -> wrapProducer(session.createProducer(invocation.getArgument(0))))
                .when(wrappedSession).createProducer(any());
        return wrappedSession;
    }

    private MessageProducer wrapProducer(MessageProducer messageProducer) throws JMSException {
        MessageProducer wrappedMessageProducer = mock(MessageProducer.class, delegatesTo(messageProducer));
        doAnswer(invocation -> {
            sendAttempts++;
            beforeSend.run();
            messageProducer.send(invocation.getArgument(0), invocation.getArgument(1),
                    invocation.getArgument(2), invocation.getArgument(3));
            return null;
        }).when(wrappedMessageProducer).send(any(Message.class), anyInt(), anyInt(), anyLong());
        return wrappedMessageProducer;
    }

    @Override
    public void close() {
        jmsTemplate.setConnectionFactory(originalConnectionFactory);
    }

    @FunctionalInterface
    interface ProviderAction {

        void run() throws JMSException;
    }
}
