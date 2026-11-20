package eu.domibus.core.jms.recovery;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.function.Consumer;

/**
 * Opt-in recovery for local JMS commit failures after a committed business transaction.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class JmsRecoveryService {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryService.class);

    private final JmsRecoveryCapture jmsRecoveryCapture;

    private final JmsRecoveryPersistenceService jmsRecoveryPersistenceService;

    private final DomainContextProvider domainContextProvider;

    private final JmsRecoveryPolicy jmsRecoveryPolicy;

    public JmsRecoveryService(JmsRecoveryCapture jmsRecoveryCapture, JmsRecoveryPersistenceService jmsRecoveryPersistenceService,
                              DomainContextProvider domainContextProvider, JmsRecoveryPolicy jmsRecoveryPolicy) {
        this.jmsRecoveryCapture = jmsRecoveryCapture;
        this.jmsRecoveryPersistenceService = jmsRecoveryPersistenceService;
        this.domainContextProvider = domainContextProvider;
        this.jmsRecoveryPolicy = jmsRecoveryPolicy;
    }

    /** The action must invoke a single transactional method through its Spring proxy. */
    public void executeWithJmsRecovery(String messageId, Runnable action) {
        executeWithJmsRecovery(messageId, action, failure -> {
            throw failure;
        });
    }

    /**
     * Invokes the failure handler only after this action's database transaction committed and its JMS commit failed.
     * Recovery persistence is attempted first; the handler must not assume it succeeded.
     * The action must invoke a single transactional method through its Spring proxy.
     */
    public void executeWithJmsRecovery(String messageId, Runnable action, Consumer<JmsPostCommitException> postCommitFailureHandler) {
        Domain domain = domainContextProvider.getCurrentDomain();
        // An existing transaction or capture scope prevents reliable recovery tracking.
        // Execute the action without recovery when its transaction cannot be tracked safely.
        if (!canCaptureRecoveryMessages()) {
            executeWithoutCapture(messageId, domain, action);
            return;
        }
        if (!jmsRecoveryPolicy.isRecoveryEnabled()) {
            LOG.debug("Executing action without JMS recovery for message [{}] in domain [{}]: recovery is disabled", messageId, domain.getCode());
            action.run();
            return;
        }
        LOG.debug("Starting JMS recovery capture for message [{}] in domain [{}]", messageId, domain.getCode());
        JmsRecoveryContext jmsRecoveryContext = jmsRecoveryCapture.openCaptureScope();
        try {
            action.run();
            LOG.debug("Transactional action completed for message [{}] in domain [{}] with [{}] captured JMS messages; no recovery is required",
                    messageId, domain.getCode(), jmsRecoveryContext.getSnapshotCount());
        } catch (RuntimeException failure) {
            handleTransactionFailure(messageId, domain, jmsRecoveryContext, failure, postCommitFailureHandler);
        } finally {
            jmsRecoveryCapture.closeCaptureScope();
        }
    }

    public boolean isCaptureScopeOpen() {
        return jmsRecoveryCapture.isCaptureScopeOpen();
    }

    private boolean canCaptureRecoveryMessages() {
        return !jmsRecoveryCapture.hasCaptureScopeOrTransactionContext();
    }

    private void executeWithoutCapture(String messageId, Domain domain, Runnable action) {
        jmsRecoveryCapture.invalidateTransactionTracking();
        LOG.warn("Executing action without JMS recovery for message [{}] in domain [{}]: capture open [{}], transaction active [{}], synchronization active [{}]",
                messageId, domain.getCode(), jmsRecoveryCapture.isCaptureScopeOpen(), TransactionSynchronizationManager.isActualTransactionActive(),
                TransactionSynchronizationManager.isSynchronizationActive());
        action.run();
    }

    private void handleTransactionFailure(String messageId, Domain domain, JmsRecoveryContext jmsRecoveryContext, RuntimeException failure,
                                          Consumer<JmsPostCommitException> postCommitFailureHandler) {
        LOG.warn("Transactional action failed for message [{}] in domain [{}]; evaluating JMS recovery",
                messageId, domain.getCode(), failure);
        if (jmsRecoveryContext.hasCommittedTransaction() && isPostCommitJmsFailure(failure)) {
            LOG.debug("Recognized JMS commit failure after database commit for message [{}] in domain [{}]; captured messages [{}], recoverable [{}]",
                    messageId, domain.getCode(), jmsRecoveryContext.getSnapshotCount(), jmsRecoveryContext.canRecover());
            boolean recoveryPersisted = false;
            if (jmsRecoveryContext.canRecover()) {
                recoveryPersisted = persistRecoveryBatch(messageId, domain, jmsRecoveryContext, failure);
            } else {
                LOG.error("No recoverable JMS snapshots for message [{}] in domain [{}] after database commit with [{}] captured messages; manual notification reconciliation is required",
                        messageId, domain.getCode(), jmsRecoveryContext.getSnapshotCount(), failure);
            }
            // Notification recovery cannot undo the committed business outcome.
            postCommitFailureHandler.accept(new JmsPostCommitException(failure, recoveryPersisted));
            return;
        }
        LOG.debug("Skipping JMS recovery for message [{}] in domain [{}]: owned database commit confirmed [{}], failure type [{}]",
                messageId, domain.getCode(), jmsRecoveryContext.hasCommittedTransaction(), failure.getClass().getName());
        throw failure;
    }

    private boolean persistRecoveryBatch(String messageId, Domain domain, JmsRecoveryContext jmsRecoveryContext, RuntimeException failure) {
        try {
            long batchId = jmsRecoveryPersistenceService.saveRecoveryBatch(messageId, jmsRecoveryContext.getSnapshots());
            LOG.warn("Persisted JMS recovery batch [{}] for message [{}] in domain [{}] after database commit with [{}] captured JMS messages",
                    batchId, messageId, domain.getCode(), jmsRecoveryContext.getSnapshotCount());
            return true;
        } catch (RuntimeException persistenceFailure) {
            failure.addSuppressed(persistenceFailure);
            LOG.error("Could not persist JMS recovery for message [{}] in domain [{}]; manual notification reconciliation is required",
                    messageId, domain.getCode(), persistenceFailure);
            return false;
        }
    }

    private boolean isPostCommitJmsFailure(Throwable failure) {
        return ExceptionUtils.throwableOfType(failure, SynchedLocalTransactionFailedException.class) != null;
    }
}
