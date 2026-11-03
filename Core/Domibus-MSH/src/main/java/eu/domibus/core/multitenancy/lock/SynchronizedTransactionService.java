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
 * Executes work in a transaction that is completed while a given Java lock is still held.
 * <p>
 * Order: begin the transaction and take its JDBC connection, take the lock, run the work, commit, release the lock.
 * <ul>
 * <li>The connection is taken before the lock. Threads that already hold a connection can wait for the lock, so the
 * lock owner must not wait for a connection from the pool: it would wait for those threads while they wait for it.</li>
 * <li>The transaction is completed under the lock, so that nobody who waits for the lock can proceed before the work
 * is committed or rolled back.</li>
 * </ul>
 * The transaction is handled with the transaction manager, not with {@code TransactionTemplate} or
 * {@code @Transactional}: those complete the transaction after their callback has returned, that is after the lock
 * has been released.
 * <p>
 * The work must stay short and must not request further connections, for example through a REQUIRES_NEW
 * transaction, because it runs while other threads wait for the lock. The transaction has the REQUIRED propagation:
 * a transaction joined from a caller is completed by the caller, which must hold the same lock until then.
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
     * Runs the work in a transaction under the lock; see the class description for the order.
     * On failure the transaction is rolled back, {@code onFailure} runs while the lock is still held and the
     * exception is rethrown.
     *
     * @param lock      the Java lock to hold until the transaction has been completed
     * @param work      the work to run inside the transaction and under the lock
     * @param onFailure invoked under the lock when the work or the completion of the transaction fails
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
     * Variant for checked business exceptions. Like Spring's default @Transactional policy, checked exceptions
     * do not request rollback; runtime failures and errors do. Completion still happens while holding the lock.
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
            // entityManager: the JPA EntityManager bound to the current transaction.
            // unwrap(Session.class): JPA has no access to the JDBC connection, so we take the underlying Hibernate session.
            // doWork(...): Hibernate passes the session's JDBC connection to the callback, taking it from the pool if
            // the session has none yet. The callback is empty on purpose: no SQL runs here, the connection only gets
            // assigned to the transaction, which keeps it until it completes. A joined transaction already has it.
            entityManager.unwrap(Session.class).doWork(connection -> {
            });
        } catch (RuntimeException | Error failure) {
            // nothing was changed yet: end the transaction we began before rethrowing
            cleanUpAfterFailure(() -> rollbackIfNotCompleted(transaction), failure);
            throw failure;
        }
        return transaction;
    }

    /** Always attempt both rollback and cache cleanup, preserving the operation's original failure. */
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
     * A failed commit has already been rolled back and completed by Spring, and rolling back a completed transaction
     * would fail and hide the original exception.
     */
    private void rollbackIfNotCompleted(TransactionStatus transaction) {
        if (!transaction.isCompleted()) {
            transactionManager.rollback(transaction);
        }
    }
}
