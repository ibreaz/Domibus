package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.core.ebms3.sender.MessageSenderErrorHandler;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.attempt.MessageAttemptDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.Session;
import jakarta.jms.TransactionRolledBackException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jms.connection.ConnectionFactoryUtils;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UpdateRetryLoggingServiceIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UpdateRetryLoggingServiceIT.class);

    @Autowired
    private MessageDaoTestUtil messageDaoTestUtil;
    @Autowired
    private MessageSenderErrorHandler messageSenderErrorHandler;
    @Autowired
    private UserMessageLogDefaultService userMessageLogService;
    @Autowired
    private MessageAttemptDao messageAttemptDao;
    @Autowired
    private PlatformTransactionManager platformTransactionManager;

    private String messageId;
    private Long entityId;

    @BeforeEach
    void setUp() throws Exception {
        uploadPMode();
        when(backendConnectorProvider.getBackendConnector(anyString())).thenReturn(backendConnectorMock);
        messageId = "UpdateRetryLoggingServiceIT-" + UUID.randomUUID();
        entityId = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                messageId, new Date(), MSHRole.SENDING, MessageStatus.SEND_ENQUEUED).getEntityId();
    }

    @AfterEach
    void tearDown() {
        if (entityId != null) {
            errorLogService.deleteErrorLogsByMessageIdInError(List.of(entityId));
            itTestsService.deleteAllMessages(messageId);
        }
        LOG.removeMDC(DomibusLogger.MDC_MESSAGE_ID);
    }

    @ParameterizedTest
    @EnumSource(value = MessageStatus.class, names = {"ACKNOWLEDGED", "ACKNOWLEDGED_WITH_WARNING"})
    void acknowledgedMessageIsNotRetriedAfterJmsCommitFailure(MessageStatus acknowledgedStatus) throws Exception {
        SynchedLocalTransactionFailedException failure = commitStatusThenFailJms(acknowledgedStatus);
        UserMessageLog before = userMessageLogDao.findByEntityId(entityId);
        // The database commit has succeeded even though the subsequent JMS commit failed.
        assertEquals(acknowledgedStatus, before.getMessageStatus());

        LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
        messageSenderErrorHandler.handleError(failure);

        UserMessageLog after = userMessageLogDao.findByEntityId(entityId);
        assertAll(
                () -> assertEquals(acknowledgedStatus, after.getMessageStatus()),
                () -> assertEquals(before.getSendAttempts(), after.getSendAttempts()),
                () -> assertEquals(before.getScheduled(), after.getScheduled()),
                () -> assertEquals(before.getNextAttempt(), after.getNextAttempt()),
                () -> assertNull(after.getFailed()),
                () -> assertTrue(messageAttemptDao.findByMessageId(messageId, MSHRole.SENDING).isEmpty()));
    }

    @ParameterizedTest
    @EnumSource(value = MessageStatus.class, names = {"SEND_ENQUEUED", "WAITING_FOR_RETRY"})
    void unfinishedMessageIsRetriedAfterJmsCommitFailure(MessageStatus status) throws Exception {
        SynchedLocalTransactionFailedException failure = commitStatusThenFailJms(status);
        assertEquals(status, userMessageLogDao.getMessageStatus(entityId));

        LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
        messageSenderErrorHandler.handleError(failure);

        UserMessageLog after = userMessageLogDao.findByEntityId(entityId);
        assertAll(
                () -> assertEquals(MessageStatus.WAITING_FOR_RETRY, after.getMessageStatus()),
                () -> assertEquals(2, after.getSendAttempts()),
                () -> assertNull(after.getScheduled()),
                () -> assertNotNull(after.getNextAttempt()),
                () -> assertNull(after.getFailed()),
                () -> assertEquals(1, messageAttemptDao.findByMessageId(messageId, MSHRole.SENDING).size()));
    }

    private SynchedLocalTransactionFailedException commitStatusThenFailJms(MessageStatus status) throws Exception {
        ConnectionFactory connectionFactory = mock(ConnectionFactory.class);
        Connection connection = mock(Connection.class);
        Session session = mock(Session.class);
        when(connectionFactory.createConnection()).thenReturn(connection);
        when(connection.createSession(anyBoolean(), anyInt())).thenReturn(session);
        when(session.getTransacted()).thenReturn(true);
        doThrow(new TransactionRolledBackException("Transaction completion in doubt due to failover"))
                .when(session).commit();

        SynchedLocalTransactionFailedException failure = assertThrows(SynchedLocalTransactionFailedException.class,
                () -> new TransactionTemplate(platformTransactionManager).executeWithoutResult(transaction -> {
                    UserMessageLog log = userMessageLogDao.findByEntityId(entityId);
                    log.setSendAttempts(1);
                    log.setSendAttemptsMax(5);
                    log.setScheduled(new Date());
                    log.setNextAttempt(null);
                    userMessageLogService.updateUserMessageStatus(log.getUserMessage(), log, status);

                    // Use Spring's real transaction synchronization to fail JMS after the database commit.
                    assertSame(session, assertDoesNotThrow(() ->
                            ConnectionFactoryUtils.getTransactionalSession(connectionFactory, null, true)));
                }));
        verify(session).commit();
        assertInstanceOf(TransactionRolledBackException.class, failure.getCause());
        return failure;
    }
}
