package eu.domibus.core.jms.recovery;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;

import java.util.ArrayList;
import java.util.List;

/**
 * State and captured JMS messages for one operation with JMS recovery.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoveryContext {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryContext.class);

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

    void addSnapshot(JmsMessageSnapshot snapshot) {
        snapshots.add(snapshot);
    }

    boolean isSupported() {
        return supported;
    }

    void setSupported(boolean supported) {
        this.supported = supported;
    }

    boolean bindToTransaction(boolean transactionActive, boolean synchronizationActive) {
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

    boolean isActive() {
        return getTransactionState() == TransactionState.ACTIVE;
    }

    void suspend() {
        if (isActive()) {
            setTransactionState(TransactionState.SUSPENDED);
        }
    }

    void resume() {
        if (getTransactionState() == TransactionState.SUSPENDED) {
            setTransactionState(TransactionState.ACTIVE);
        }
    }

    void complete(int status) {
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

    void invalidateTransactionTracking() {
        setSupported(false);
        setTransactionState(TransactionState.INVALID);
    }

    TransactionState getTransactionState() {
        return transactionState;
    }

    private void setTransactionState(TransactionState transactionState) {
        this.transactionState = transactionState;
    }

    TransactionSynchronization getTransactionSynchronization() {
        return transactionSynchronization;
    }

    void setTransactionSynchronization(TransactionSynchronization transactionSynchronization) {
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
