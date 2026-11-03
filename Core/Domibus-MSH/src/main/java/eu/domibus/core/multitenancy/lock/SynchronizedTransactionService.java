package eu.domibus.core.multitenancy.lock;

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
 * Executes work under a Java lock with REQUIRED transaction propagation. Begins or joins a transaction and obtains
 * its JDBC connection before acquiring the lock. A transaction started here is committed or rolled back while the
 * lock is held. A caller's transaction remains open; the caller must hold the same lock until it completes.
 * <p>
 * Obtaining the connection first avoids holding the lock while waiting for a connection held by another thread
 * that is waiting for this lock. Completing a transaction started here under the lock prevents another lock holder from reading
 * database state before that transaction completes.
 * <p>
 * Starting a {@code TransactionTemplate} inside a synchronized block could acquire its connection under the lock.
 * Putting the synchronized block inside the transaction callback would complete a new transaction after releasing
 * the lock. The transaction manager is called explicitly to control both connection acquisition and completion.
 * <p>
 * The work must stay short and must not request an additional connection, for example through a REQUIRES_NEW
 * transaction, while holding the lock: that connection could be held by another thread waiting for the same lock.
 *
 * @since 5.2.2
 */
@Service
public class SynchronizedTransactionService {

    private final PlatformTransactionManager transactionManager;

    // used only to take the transaction's JDBC connection, see beginTransactionHoldingConnection
    @PersistenceContext
    private EntityManager entityManager;

    public SynchronizedTransactionService(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    /**
     * Registers an action for completion without a confirmed commit, including an unknown outcome.
     * Requires active transaction synchronization; a joined transaction completes with its caller.
     */
    public void onCompletionWithoutCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    action.run();
                }
            }
        });
    }

    /**
     * Runs the work under the lock, completing a transaction started here before releasing it.
     * If the work or transaction completion throws a RuntimeException or Error, requests rollback unless already
     * completed, invokes {@code onFailure} under the lock even if rollback fails, and rethrows the original failure.
     * For a caller's transaction, rollback marks it rollback-only; its completion remains with the caller.
     * A failure while obtaining the transaction or connection occurs before the lock and does not invoke
     * {@code onFailure}, since the work has not run.
     *
     * @param lock      the Java lock held during the work and completion of a transaction started here
     * @param work      the work to run inside the transaction and under the lock
     * @param onFailure cleanup invoked under the lock on a work or transaction-completion failure
     * @return the result of the work
     */
    public <T> T execute(Object lock, Supplier<T> work, Runnable onFailure) {
        return executeChecked(lock, work::get, onFailure);
    }

    @FunctionalInterface
    public interface TransactionWork<T, E extends Exception> {
        T execute() throws E;
    }

    /**
     * Variant for checked business exceptions, with the same connection, lock and failure handling as {@link #execute}.
     * Like Spring's default @Transactional policy, checked exceptions do not request rollback: commit is requested
     * before rethrowing them. A transaction started here completes under the lock; a caller's transaction remains
     * open for the caller to complete. RuntimeException and Error follow the rollback and cleanup path.
     */
    public <T, E extends Exception> T executeChecked(Object lock, TransactionWork<T, E> work, Runnable onFailure) throws E {
        // begin the transaction and take its connection now, before waiting for the lock
        final TransactionStatus transaction = beginTransactionHoldingConnection();
        synchronized (lock) {
            try {
                final T result;
                try {
                    result = work.execute();
                } catch (RuntimeException | Error failure) {
                    throw failure;
                } catch (Exception businessFailure) {
                    transactionManager.commit(transaction);
                    throw businessFailure;
                }
                // committed while the lock is still held; a joined transaction is committed by its owner
                transactionManager.commit(transaction);
                return result;
            } catch (RuntimeException | Error failure) {
                cleanUpAfterFailure(() -> rollbackIfNotCompleted(transaction), failure);
                cleanUpAfterFailure(onFailure, failure);
                throw failure;
            }
        }
    }

    /**
     * Begins the transaction, or joins the caller's one, and makes the JDBC connection of that transaction be taken
     * from the pool now instead of on the first SQL statement, which would run under the lock.
     */
    private TransactionStatus beginTransactionHoldingConnection() {
        // the default definition uses REQUIRED, the same as @Transactional: begins a transaction or joins the caller's one
        final TransactionStatus transaction = transactionManager.getTransaction(new DefaultTransactionDefinition());
        try {
            // Use the Hibernate Session to obtain the transaction's JDBC connection before acquiring the lock.
            // The callback executes no SQL: it forces acquisition if the connection has not yet been obtained,
            // including when joining a caller's transaction whose connection acquisition is still deferred.
            entityManager.unwrap(Session.class).doWork(connection -> {
            });
        } catch (RuntimeException | Error failure) {
            // The work has not run: roll back a new transaction or mark the caller's transaction rollback-only.
            cleanUpAfterFailure(() -> rollbackIfNotCompleted(transaction), failure);
            throw failure;
        }
        return transaction;
    }

    /** Runs one cleanup action, attaching its failure as suppressed without replacing the original failure. */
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
     * Request rollback only while the transaction status is not completed. A second completion request would fail
     * and obscure the original failure; a completed status alone does not establish whether the transaction committed.
     */
    private void rollbackIfNotCompleted(TransactionStatus transaction) {
        if (!transaction.isCompleted()) {
            transactionManager.rollback(transaction);
        }
    }
}
