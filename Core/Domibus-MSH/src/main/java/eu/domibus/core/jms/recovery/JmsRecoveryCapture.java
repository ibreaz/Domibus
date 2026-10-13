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

import java.util.ArrayList;
import java.util.List;

/**
 * The caller owns the scope until after the transactional proxy has returned or thrown.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component
public class JmsRecoveryCapture {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryCapture.class);

    private final ThreadLocal<Scope> captureScopeThreadLocal = new ThreadLocal<>();

    private final JmsRecoveryBeanResolver jmsRecoveryBeanResolver;

    public JmsRecoveryCapture(JmsRecoveryBeanResolver jmsRecoveryBeanResolver) {
        this.jmsRecoveryBeanResolver = jmsRecoveryBeanResolver;
    }

    Scope openCaptureScope() {
        if (captureScopeThreadLocal.get() != null) {
            throw new DomibusJMSException("Nested JMS recovery capture is unsupported");
        }
        Scope scope = new Scope();
        captureScopeThreadLocal.set(scope);
        LOG.debug("Opened JMS recovery capture scope");
        return scope;
    }

    boolean isCaptureScopeOpen() {
        return captureScopeThreadLocal.get() != null;
    }

    boolean hasCaptureScopeOrTransactionContext() {
        return isCaptureScopeOpen() || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive();
    }

    void invalidateTransactionTracking() {
        Scope scope = captureScopeThreadLocal.get();
        if (scope != null) {
            LOG.debug("Invalidating JMS recovery transaction tracking for the current capture scope");
            scope.invalidateTransactionTracking();
        } else if (LOG.isTraceEnabled()) {
            LOG.trace("Skipping JMS recovery transaction tracking invalidation: no capture scope is open");
        }
    }

    /** Called before any JMS sends. Repeated calls in the same transaction keep the original binding. */
    public void bindToCurrentTransaction() {
        Scope scope = captureScopeThreadLocal.get();
        if (scope == null) {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Skipping JMS recovery transaction binding: no capture scope is open for this operation");
            }
            return;
        }
        if (isBoundToCurrentTransaction(scope)) {
            LOG.debug("JMS recovery capture is already bound to the current transaction; keeping the existing synchronization");
            return;
        }
        if (!scope.bindToTransaction(TransactionSynchronizationManager.isActualTransactionActive(),
                TransactionSynchronizationManager.isSynchronizationActive())) {
            LOG.debug("Skipping JMS recovery transaction synchronization registration: capture could not be bound to the current transaction");
            return;
        }
        TransactionSynchronization transactionSynchronization = createTransactionSynchronization(scope);
        scope.setTransactionSynchronization(transactionSynchronization);
        // Track whether this database transaction committed so recovery can distinguish a later JMS commit failure from rollback.
        // Suspend capture during nested REQUIRES_NEW transactions and resume it only for this transaction.
        TransactionSynchronizationManager.registerSynchronization(transactionSynchronization);
        LOG.debug("Bound JMS recovery capture to the current transaction");
    }

    private boolean isBoundToCurrentTransaction(Scope scope) {
        if (!scope.isActive() || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return false;
        }
        // The registered synchronization identifies the owning transaction, even when transaction names are identical.
        for (TransactionSynchronization transactionSynchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (transactionSynchronization == scope.getTransactionSynchronization()) {
                return true;
            }
        }
        return false;
    }

    private TransactionSynchronization createTransactionSynchronization(Scope scope) {
        return new TransactionSynchronization() {
            @Override
            public void suspend() {
                scope.suspend();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("JMS recovery capture after transaction suspension: state [{}], captured messages [{}]", scope.getTransactionState(), scope.getSnapshotCount());
                }
            }

            @Override
            public void resume() {
                scope.resume();
                if (LOG.isDebugEnabled()) {
                    LOG.debug("JMS recovery capture after transaction resumption: state [{}], captured messages [{}]", scope.getTransactionState(), scope.getSnapshotCount());
                }
            }

            @Override
            public void afterCompletion(int status) {
                scope.complete(status);
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Transaction completed for JMS recovery capture: state [{}], captured messages [{}]",
                            scope.getTransactionState(), scope.getSnapshotCount());
                }
            }
        };
    }

    public void captureMessage(InternalJmsMessage message, Queue destination) {
        captureMessage(message, destination, null);
    }

    public void captureMessage(InternalJmsMessage message, Queue destination, JmsOperations jmsOperations) {
        Scope scope = getActiveCaptureScope();
        if (scope == null) {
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
            recordSnapshot(scope, snapshot);
        } catch (RuntimeException unsupported) {
            disableCapture(scope, unsupported);
        }
    }

    public void captureMessage(InternalJmsMessage message, String destination) {
        captureMessage(message, destination, null);
    }

    public void captureMessage(InternalJmsMessage message, String destination, JmsOperations jmsOperations) {
        Scope scope = getActiveCaptureScope();
        if (scope == null) {
            return;
        }
        try {
            if (StringUtils.isBlank(destination)) {
                throw new DomibusJMSException("JMS recovery requires a destination name for a String queue send");
            }
            JmsMessageSnapshot snapshot = JmsMessageSnapshot.snapshot(message, destination, null,
                    jmsRecoveryBeanResolver.findJmsOperationsBeanName(jmsOperations));
            recordSnapshot(scope, snapshot);
        } catch (RuntimeException unsupported) {
            disableCapture(scope, unsupported);
        }
    }

    /** Keep the normal send path free of snapshot allocation and bean resolution when capture is inactive. */
    private Scope getActiveCaptureScope() {
        Scope scope = captureScopeThreadLocal.get();
        if (scope != null && scope.isSupported() && scope.isActive()) {
            return scope;
        }
        if (LOG.isTraceEnabled()) {
            if (scope != null) {
                LOG.trace("Skipping JMS recovery message capture: supported [{}], state [{}]",
                        scope.isSupported(), scope.getTransactionState());
            } else {
                LOG.trace("Skipping JMS recovery message capture: no capture scope is open");
            }
        }
        return null;
    }

    private void recordSnapshot(Scope scope, JmsMessageSnapshot snapshot) {
        scope.addSnapshot(snapshot);
        if (LOG.isTraceEnabled()) {
            LOG.trace("Captured JMS recovery message [{}] for destination [{}], destination bean [{}], sender bean [{}], message type [{}]",
                    scope.getSnapshotCount(), snapshot.destination(), snapshot.destinationBean(),
                    snapshot.jmsOperationsBeanName(), snapshot.messageType());
        }
    }

    private void disableCapture(Scope scope, RuntimeException unsupported) {
        scope.setSupported(false);
        LOG.error("JMS recovery capture is unavailable for this transaction; manual reconciliation may be required if JMS commit fails", unsupported);
    }

    void closeCaptureScope() {
        Scope scope = captureScopeThreadLocal.get();
        captureScopeThreadLocal.remove();
        if (scope != null) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Closed JMS recovery capture scope with [{}] captured messages", scope.getSnapshotCount());
            }
        } else if (LOG.isTraceEnabled()) {
            LOG.trace("Skipping JMS recovery capture cleanup: no capture scope is open");
        }
    }

    static class Scope {
        /**
         * Whether capture remains safe for all eligible JMS messages in this scope.
         * Snapshot or destination capture failure, or invalid transaction tracking, sets this to false
         * to prevent replay of an incomplete batch. A capture failure alone preserves database commit
         * evidence, allowing the committed business outcome to remain protected.
         */
        private boolean supported = true;

        private TransactionState transactionState = TransactionState.NEW;

        private TransactionSynchronization transactionSynchronization;

        private final List<JmsMessageSnapshot> snapshots = new ArrayList<>();

        boolean canRecover() {
            return isSupported() && hasCommittedTransaction() && getSnapshotCount() > 0;
        }

        /** Commit evidence is independent of whether every JMS message could be captured. */
        boolean hasCommittedTransaction() {
            return getTransactionState() == TransactionState.COMMITTED;
        }

        List<JmsMessageSnapshot> getSnapshots() {
            return List.copyOf(snapshots);
        }

        int getSnapshotCount() {
            return snapshots.size();
        }

        private void addSnapshot(JmsMessageSnapshot snapshot) {
            snapshots.add(snapshot);
        }

        private boolean isSupported() {
            return supported;
        }

        private void setSupported(boolean supported) {
            this.supported = supported;
        }

        private boolean bindToTransaction(boolean transactionActive, boolean synchronizationActive) {
            if (getTransactionState() != TransactionState.NEW) {
                LOG.warn("Rejecting JMS recovery binding to a different transaction or an inactive scope: state [{}]; disabling recovery for this operation",
                        getTransactionState());
                invalidateTransactionTracking();
                return false;
            }
            if (!transactionActive || !synchronizationActive) {
                LOG.warn("Disabling JMS recovery capture because transaction ownership cannot be established: state [{}], transaction active [{}], synchronization active [{}]",
                        getTransactionState(), transactionActive, synchronizationActive);
                invalidateTransactionTracking();
                return false;
            }
            setTransactionState(TransactionState.ACTIVE);
            return true;
        }

        private boolean isActive() {
            return getTransactionState() == TransactionState.ACTIVE;
        }

        private void suspend() {
            if (isActive()) {
                setTransactionState(TransactionState.SUSPENDED);
            }
        }

        private void resume() {
            if (getTransactionState() == TransactionState.SUSPENDED) {
                setTransactionState(TransactionState.ACTIVE);
            }
        }

        private void complete(int status) {
            if (getTransactionState() == TransactionState.INVALID) {
                LOG.trace("Ignoring transaction completion status [{}]: JMS recovery capture was already invalidated", status);
                return;
            }
            switch (status) {
                case TransactionSynchronization.STATUS_COMMITTED -> setTransactionState(TransactionState.COMMITTED);
                case TransactionSynchronization.STATUS_ROLLED_BACK -> setTransactionState(TransactionState.ROLLED_BACK);
                default -> {
                    LOG.warn("Disabling JMS recovery capture after unknown transaction completion status [{}]", status);
                    invalidateTransactionTracking();
                }
            }
        }

        private void invalidateTransactionTracking() {
            setSupported(false);
            setTransactionState(TransactionState.INVALID);
        }

        private TransactionState getTransactionState() {
            return transactionState;
        }

        private void setTransactionState(TransactionState transactionState) {
            this.transactionState = transactionState;
        }

        private TransactionSynchronization getTransactionSynchronization() {
            return transactionSynchronization;
        }

        private void setTransactionSynchronization(TransactionSynchronization transactionSynchronization) {
            this.transactionSynchronization = transactionSynchronization;
        }

        /** Lifecycle of the owning database transaction; support for capturing messages is tracked separately. */
        private enum TransactionState {
            /** The scope is open but has not yet bound to a transaction. */
            NEW,

            /** Bound to the current transaction; supported JMS messages can be captured. */
            ACTIVE,

            /** The owning transaction is suspended; messages from nested transactions are excluded. */
            SUSPENDED,

            /** The owning database transaction committed; recovery additionally requires supported snapshots. */
            COMMITTED,

            /** The owning database transaction rolled back; captured messages must not be recovered. */
            ROLLED_BACK,

            /** Ownership or completion cannot be trusted; capture and recovery stay disabled, even after resume or completion. */
            INVALID
        }
    }
}
