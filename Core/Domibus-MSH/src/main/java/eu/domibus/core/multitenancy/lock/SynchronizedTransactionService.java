package eu.domibus.core.multitenancy.lock;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.function.Supplier;

/**
 * Runs work under a Java lock, starting a transaction if none exists or joining the
 * caller's transaction (REQUIRED propagation).
 * Obtains the transaction's JDBC connection before acquiring the lock to avoid
 * a deadlock with threads that hold connections while waiting for the same lock.
 * Used, for example, by CachingPModeProvider.updatePModes for PMode upload and
 * Restore, and by PartyServiceImpl.updateParties for Admin Console Parties Save.
 *
 * Completes a transaction started by this service before releasing the lock.
 * An existing caller transaction remains open; the caller must hold the same
 * lock until that transaction completes.
 *
 * Work executed under the lock must not acquire additional JDBC connections,
 * including through REQUIRES_NEW transactions.
 *
 * @since 5.2.2
 */
@Service
public class SynchronizedTransactionService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SynchronizedTransactionService.class);

    private final PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    public SynchronizedTransactionService(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    /**
     * Registers an action to run after rollback or an unknown transaction outcome.
     * Requires active transaction synchronization.
     */
    public void onCompletionWithoutCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    LOG.debug("Running action after transaction completion without commit; status [{}]", status);
                    action.run();
                }
            }
        });
    }

    /**
     * Runs the work using the transaction and lock rules described above.
     * On RuntimeException or Error during work or completion, attempts rollback and runs {@code onFailure}
     * under the lock, preserving the original failure. Failure to obtain the transaction or JDBC connection
     * does not invoke {@code onFailure}.
     */
    public <T> T execute(Object lock, Supplier<T> work, Runnable onFailure) {
        return executeChecked(lock, work::get, onFailure);
    }

    /**
     * Operation passed to {@link SynchronizedTransactionService#executeChecked}, run inside the transaction
     * and under the supplied lock. Allows checked exceptions to propagate without wrapping them in RuntimeException.
     *
     * @param <T> the result type
     * @param <E> the exception type the operation can throw
     */
    @FunctionalInterface
    public interface TransactionWork<T, E extends Exception> {
        T execute() throws E;
    }

    /**
     * Variant of {@link #execute} that allows checked exceptions.
     * Requests commit before rethrowing a checked exception, matching Spring's default rollback policy.
     * If commit fails, propagates that failure with the checked exception suppressed.
     */
    public <T, E extends Exception> T executeChecked(Object lock, TransactionWork<T, E> work, Runnable onFailure) throws E {
        final int lockId = System.identityHashCode(lock);
        LOG.debug("Starting transaction work for Java lock [{}]", lockId);
        final TransactionStatus transaction = beginTransactionHoldingConnection();
        LOG.debug("Waiting for Java lock [{}]; new transaction [{}]", lockId, transaction.isNewTransaction());
        synchronized (lock) {
            LOG.debug("Acquired Java lock [{}]", lockId);
            try {
                final T result;
                try {
                    result = work.execute();
                } catch (RuntimeException | Error failure) {
                    throw failure;
                } catch (Exception businessFailure) {
                    LOG.debug("Requesting commit after checked exception; lock [{}], new transaction [{}]", lockId, transaction.isNewTransaction());
                    try {
                        transactionManager.commit(transaction);
                    } catch (RuntimeException | Error commitFailure) {
                        commitFailure.addSuppressed(businessFailure);
                        throw commitFailure;
                    }
                    LOG.debug("Commit request returned; lock [{}], caller transaction remains open [{}]", lockId, !transaction.isNewTransaction());
                    throw businessFailure;
                }
                LOG.debug("Requesting commit; lock [{}], new transaction [{}]", lockId, transaction.isNewTransaction());
                transactionManager.commit(transaction);
                LOG.debug("Commit request returned; lock [{}], caller transaction remains open [{}]", lockId, !transaction.isNewTransaction());
                return result;
            } catch (RuntimeException | Error failure) {
                cleanUpAfterFailure(() -> rollbackIfNotCompleted(transaction), failure);
                LOG.debug("Running failure cleanup under Java lock [{}]", lockId);
                cleanUpAfterFailure(onFailure, failure);
                throw failure;
            }
        }
    }

    /**
     * Begins or joins a REQUIRED transaction and obtains its JDBC connection before the lock.
     * Requests rollback if connection acquisition fails, preserving the original failure.
     */
    private TransactionStatus beginTransactionHoldingConnection() {
        final TransactionStatus transaction = transactionManager.getTransaction(new DefaultTransactionDefinition());
        try {
            LOG.debug("Obtaining JDBC connection; new transaction [{}]", transaction.isNewTransaction());
            // The empty callback forces JDBC connection acquisition without executing SQL.
            entityManager.unwrap(Session.class).doWork(connection -> {
            });
            LOG.debug("JDBC connection obtained; new transaction [{}]", transaction.isNewTransaction());
        } catch (RuntimeException | Error failure) {
            cleanUpAfterFailure(() -> rollbackIfNotCompleted(transaction), failure);
            throw failure;
        }
        return transaction;
    }

    /** Runs cleanup without replacing the original failure; any cleanup failure is added as suppressed. */
    private void cleanUpAfterFailure(Runnable cleanup, Throwable failure) {
        try {
            cleanup.run();
        } catch (RuntimeException | Error cleanupFailure) {
            if (cleanupFailure != failure) {
                failure.addSuppressed(cleanupFailure);
            }
        }
    }

    /**
     * Rolls back an unfinished transaction, or marks a caller's transaction rollback-only.
     * Skips completed statuses to avoid hiding the original failure with a second completion attempt.
     */
    private void rollbackIfNotCompleted(TransactionStatus transaction) {
        if (!transaction.isCompleted()) {
            LOG.debug("Requesting rollback; new transaction [{}]", transaction.isNewTransaction());
            transactionManager.rollback(transaction);
            LOG.debug("Rollback request returned; caller transaction remains open [{}]", !transaction.isNewTransaction());
        } else {
            LOG.debug("Skipping rollback: transaction status is already completed");
        }
    }
}
