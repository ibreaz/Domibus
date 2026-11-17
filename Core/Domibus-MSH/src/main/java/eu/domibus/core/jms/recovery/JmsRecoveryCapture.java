package eu.domibus.core.jms.recovery;

import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;

import jakarta.jms.Queue;

import org.apache.commons.lang3.StringUtils;
import org.springframework.jms.core.JmsOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The caller owns the scope until after the transactional proxy has returned or thrown.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component
public class JmsRecoveryCapture {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryCapture.class);

    private final ThreadLocal<JmsRecoveryContext> jmsRecoveryContextThreadLocal = new ThreadLocal<>();

    private final JmsRecoveryBeanResolver jmsRecoveryBeanResolver;

    public JmsRecoveryCapture(JmsRecoveryBeanResolver jmsRecoveryBeanResolver) {
        this.jmsRecoveryBeanResolver = jmsRecoveryBeanResolver;
    }

    JmsRecoveryContext openCaptureScope() {
        if (jmsRecoveryContextThreadLocal.get() != null) {
            throw new DomibusJMSException("Nested JMS recovery capture is unsupported");
        }
        JmsRecoveryContext jmsRecoveryContext = new JmsRecoveryContext();
        jmsRecoveryContextThreadLocal.set(jmsRecoveryContext);
        LOG.debug("Opened JMS recovery capture scope");
        return jmsRecoveryContext;
    }

    boolean isCaptureScopeOpen() {
        return jmsRecoveryContextThreadLocal.get() != null;
    }

    boolean hasCaptureScopeOrTransactionContext() {
        return isCaptureScopeOpen() || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive();
    }

    void invalidateTransactionTracking() {
        JmsRecoveryContext jmsRecoveryContext = jmsRecoveryContextThreadLocal.get();
        if (jmsRecoveryContext != null) {
            LOG.debug("Invalidating JMS recovery transaction tracking for the current capture scope");
            jmsRecoveryContext.invalidateTransactionTracking();
        } else {
            LOG.trace("Skipping JMS recovery transaction tracking invalidation: no capture scope is open");
        }
    }

    /**
     * Called before any JMS sends. Repeated calls in the same transaction keep the original binding.
     */
    public void bindToCurrentTransaction() {
        JmsRecoveryContext jmsRecoveryContext = jmsRecoveryContextThreadLocal.get();
        if (jmsRecoveryContext == null) {
            LOG.trace("Skipping JMS recovery transaction binding: no capture scope is open for this operation");
            return;
        }
        if (isBoundToCurrentTransaction(jmsRecoveryContext)) {
            LOG.debug("JMS recovery capture is already bound to the current transaction; keeping the existing synchronization");
            return;
        }
        if (!jmsRecoveryContext.bindToTransaction(TransactionSynchronizationManager.isActualTransactionActive(),
                TransactionSynchronizationManager.isSynchronizationActive())) {
            LOG.debug("Skipping JMS recovery transaction synchronization registration: capture could not be bound to the current transaction");
            return;
        }
        TransactionSynchronization transactionSynchronization = createTransactionSynchronization(jmsRecoveryContext);
        jmsRecoveryContext.setTransactionSynchronization(transactionSynchronization);
        // Track whether this database transaction committed so recovery can distinguish a later JMS commit failure from rollback.
        // Suspend capture during nested REQUIRES_NEW transactions and resume it only for this transaction.
        TransactionSynchronizationManager.registerSynchronization(transactionSynchronization);
        LOG.debug("Bound JMS recovery capture to the current transaction");
    }

    public boolean isBoundToCurrentTransaction() {
        JmsRecoveryContext jmsRecoveryContext = jmsRecoveryContextThreadLocal.get();
        return jmsRecoveryContext != null && isBoundToCurrentTransaction(jmsRecoveryContext);
    }

    private boolean isBoundToCurrentTransaction(JmsRecoveryContext jmsRecoveryContext) {
        if (!jmsRecoveryContext.isActive() || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return false;
        }
        // The registered synchronization identifies the owning transaction, even when transaction names are identical.
        for (TransactionSynchronization transactionSynchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (transactionSynchronization == jmsRecoveryContext.getTransactionSynchronization()) {
                return true;
            }
        }
        return false;
    }

    private TransactionSynchronization createTransactionSynchronization(JmsRecoveryContext jmsRecoveryContext) {
        return new TransactionSynchronization() {
            @Override
            public void suspend() {
                jmsRecoveryContext.suspend();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("JMS recovery capture after transaction suspension: state [{}], captured messages [{}]", jmsRecoveryContext.getTransactionState(), jmsRecoveryContext.getSnapshotCount());
                }
            }

            @Override
            public void resume() {
                jmsRecoveryContext.resume();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("JMS recovery capture after transaction resumption: state [{}], captured messages [{}]", jmsRecoveryContext.getTransactionState(), jmsRecoveryContext.getSnapshotCount());
                }
            }

            @Override
            public void afterCompletion(int status) {
                jmsRecoveryContext.complete(status);
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Transaction completed for JMS recovery capture: state [{}], captured messages [{}]",
                            jmsRecoveryContext.getTransactionState(), jmsRecoveryContext.getSnapshotCount());
                }
            }
        };
    }

    public void captureMessage(InternalJmsMessage message, Queue destination) {
        captureMessage(message, destination, null);
    }

    public void captureMessage(InternalJmsMessage message, Queue destination, JmsOperations jmsOperations) {
        JmsRecoveryContext jmsRecoveryContext = getActiveCaptureScope();
        if (jmsRecoveryContext == null) {
            return;
        }
        try {
            String queueBeanName = jmsRecoveryBeanResolver.findQueueBeanName(destination);
            // Custom senders must replay through the registered Queue bean.
            if (jmsOperations != null && queueBeanName == null) {
                throw new DomibusJMSException("JMS recovery with a custom JMS sender requires a configured singleton Queue bean");
            }
            JmsMessageSnapshot snapshot = JmsMessageSnapshot.snapshot(message,
                    (String) message.getProperty(JmsMessage.PROPERTY_ORIGINAL_QUEUE),
                    queueBeanName,
                    jmsRecoveryBeanResolver.findJmsOperationsBeanName(jmsOperations));
            recordSnapshot(jmsRecoveryContext, snapshot);
        } catch (RuntimeException unsupported) {
            disableCapture(jmsRecoveryContext, unsupported);
        }
    }

    public void captureMessage(InternalJmsMessage message, String destination) {
        captureMessage(message, destination, null);
    }

    public void captureMessage(InternalJmsMessage message, String destination, JmsOperations jmsOperations) {
        JmsRecoveryContext jmsRecoveryContext = getActiveCaptureScope();
        if (jmsRecoveryContext == null) {
            return;
        }
        try {
            if (StringUtils.isBlank(destination)) {
                throw new DomibusJMSException("JMS recovery requires a destination name for a String queue send");
            }
            JmsMessageSnapshot snapshot = JmsMessageSnapshot.snapshot(message, destination, null,
                    jmsRecoveryBeanResolver.findJmsOperationsBeanName(jmsOperations));
            recordSnapshot(jmsRecoveryContext, snapshot);
        } catch (RuntimeException unsupported) {
            disableCapture(jmsRecoveryContext, unsupported);
        }
    }

    /**
     * Keep the normal send path free of snapshot allocation and bean resolution when capture is inactive.
     */
    private JmsRecoveryContext getActiveCaptureScope() {
        JmsRecoveryContext jmsRecoveryContext = jmsRecoveryContextThreadLocal.get();
        if (jmsRecoveryContext != null && jmsRecoveryContext.isSupported() && jmsRecoveryContext.isActive()) {
            return jmsRecoveryContext;
        }
        if (LOG.isTraceEnabled()) {
            if (jmsRecoveryContext != null) {
                LOG.trace("Skipping JMS recovery message capture: supported [{}], state [{}]",
                        jmsRecoveryContext.isSupported(), jmsRecoveryContext.getTransactionState());
            } else {
                LOG.trace("Skipping JMS recovery message capture: no capture scope is open");
            }
        }
        return null;
    }

    private void recordSnapshot(JmsRecoveryContext jmsRecoveryContext, JmsMessageSnapshot snapshot) {
        jmsRecoveryContext.addSnapshot(snapshot);
        if (LOG.isTraceEnabled()) {
            LOG.trace("Captured JMS recovery message [{}] for destination [{}], destination bean [{}], sender bean [{}], message type [{}]",
                    jmsRecoveryContext.getSnapshotCount(), snapshot.destination(), snapshot.destinationBean(),
                    snapshot.jmsOperationsBeanName(), snapshot.messageType());
        }
    }

    private void disableCapture(JmsRecoveryContext jmsRecoveryContext, RuntimeException unsupported) {
        jmsRecoveryContext.setSupported(false);
        LOG.error("JMS recovery capture is unavailable for this transaction; manual reconciliation may be required if JMS commit fails", unsupported);
    }

    void closeCaptureScope() {
        JmsRecoveryContext jmsRecoveryContext = jmsRecoveryContextThreadLocal.get();
        jmsRecoveryContextThreadLocal.remove();
        if (jmsRecoveryContext != null) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Closed JMS recovery capture scope with [{}] captured messages", jmsRecoveryContext.getSnapshotCount());
            }
        } else if (LOG.isTraceEnabled()) {
            LOG.trace("Skipping JMS recovery capture cleanup: no capture scope is open");
        }
    }
}
