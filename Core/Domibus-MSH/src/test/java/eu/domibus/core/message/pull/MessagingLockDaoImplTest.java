package eu.domibus.core.message.pull;

import eu.domibus.api.model.MessageState;
import eu.domibus.api.property.DataBaseEngine;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.util.DateUtil;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class MessagingLockDaoImplTest {

    @Mock
    private DateUtil dateUtil;

    @Mock
    private EntityManager entityManager;

    @Mock
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @InjectMocks
    private MessagingLockDaoImpl messagingLockDao;

    @Test
    public void getNextPullMessageToProcessFirstAttempt(
            @Mock final TypedQuery query, @Mock final MessagingLock messagingLock) {

        final String messageId = "furtherAttemptMessageId";

        final int sendAttempts = 0;

        final int sendAttemptsMax = 5;
        final String mpc = "mpc", initiator = "domibus-red";

        final Date date = new Date(System.currentTimeMillis() + 20000);
        createExpectation(query, messagingLock, messageId, sendAttempts, sendAttemptsMax, date);
        final PullMessageId nextPullMessageToProcess = messagingLockDao.getNextPullMessageToProcess(mpc, initiator);
        assertNotNull(nextPullMessageToProcess);
        assertEquals(messageId, nextPullMessageToProcess.getMessageId());
        assertEquals(PullMessageState.FIRST_ATTEMPT, nextPullMessageToProcess.getState());
        assertEquals(null, nextPullMessageToProcess.getStaledReason());
        MessageState messageState;
        verify(messagingLock).setMessageState(messageState = any());
        assertEquals(MessageState.PROCESS, messageState);
    }


    @Test
    public void getNextPullMessageToProcessWithRetry(
            @Mock final TypedQuery query, @Mock final MessagingLock messagingLock) {

        final String messageId = "furtherAttemptMessageId";

        final int sendAttempts = 1;

        final int sendAttemptsMax = 5;
        final String mpc = "mpc", initiator = "domibus-red";

        final Date date = new Date(System.currentTimeMillis() + 10000);
        createExpectation(query, messagingLock, messageId, sendAttempts, sendAttemptsMax, date);
        final PullMessageId nextPullMessageToProcess = messagingLockDao.getNextPullMessageToProcess(mpc, initiator);
        assertNotNull(nextPullMessageToProcess);
        assertEquals(messageId, nextPullMessageToProcess.getMessageId());
        assertEquals(PullMessageState.RETRY, nextPullMessageToProcess.getState());
        assertEquals(null, nextPullMessageToProcess.getStaledReason());
        MessageState messageState;
        verify(messagingLock).setMessageState(messageState = any());
        assertEquals(MessageState.PROCESS, messageState);
    }

    @Test
    public void getNextPullMessageToProcessExpired(
            @Mock final TypedQuery query, @Mock final MessagingLock messagingLock) {

        final String messageId = "furtherAttemptMessageId";

        final int sendAttempts = 1;

        final int sendAttemptsMax = 5;

        final String mpc = "mpc", initiator = "domibus-red";

        final Date date = new Date(System.currentTimeMillis() - 20000);

        createExpectation(query, messagingLock, messageId, sendAttempts, sendAttemptsMax, date);
        final PullMessageId nextPullMessageToProcess = messagingLockDao.getNextPullMessageToProcess(mpc, initiator);
        assertNotNull(nextPullMessageToProcess);
        assertEquals(messageId, nextPullMessageToProcess.getMessageId());
        assertEquals(PullMessageState.EXPIRED, nextPullMessageToProcess.getState());
        assertNotNull(nextPullMessageToProcess.getStaledReason());
        MessageState messageState;
        verify(messagingLock).setMessageState(messageState = any());
        assertEquals(MessageState.DEL, messageState);
    }

    @Test
    public void getNextPullMessageToProcessMaxAttemptsReached(
            @Mock final TypedQuery query, @Mock final MessagingLock messagingLock) {

        final String messageId = "furtherAttemptMessageId";

        final int sendAttempts = 5;

        final int sendAttemptsMax = 5;

        final String mpc = "mpc", initiator = "domibus-red";

        createExpectation(query, messagingLock, messageId, sendAttempts, sendAttemptsMax, new Date());
        final PullMessageId nextPullMessageToProcess = messagingLockDao.getNextPullMessageToProcess(mpc, initiator);
        assertNotNull(nextPullMessageToProcess);
        assertEquals(messageId, nextPullMessageToProcess.getMessageId());
        assertEquals(PullMessageState.EXPIRED, nextPullMessageToProcess.getState());
        assertNotNull(nextPullMessageToProcess.getStaledReason());
        MessageState messageState;
        verify(messagingLock).setMessageState(messageState = any());
        assertEquals(MessageState.DEL, messageState);
    }


    @Test
    public void getNextPullMessageToProcessNoMessage(@Mock final TypedQuery query) {
        final String mpc = "mpc", initiator = "domibus-red";
        when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.MYSQL);
        when(entityManager.createNamedQuery("MessagingLock.lockQuerySkipBlocked_MySQL", MessagingLock.class)).thenReturn(query);
        when(query.getSingleResult()).thenThrow(new NoResultException());
        final PullMessageId nextPullMessageToProcess = messagingLockDao.getNextPullMessageToProcess(mpc, initiator);
        assertNull(nextPullMessageToProcess);
    }

    @Test
    public void delete(@Mock final Query query) {
        final String messageId = "messageId";
        when(entityManager.createNamedQuery("MessagingLock.delete")).thenReturn(query);
        messagingLockDao.delete(messageId);
        verify(query).setParameter("MESSAGE_ID", messageId);
        verify(query).executeUpdate();

    }

    private void createExpectation(@Mock TypedQuery query, @Mock MessagingLock messagingLock, String messageId, int sendAttempts, int sendAttemptsMax, Date date) {
        when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.MYSQL);
        when(entityManager.createNamedQuery("MessagingLock.lockQuerySkipBlocked_MySQL", MessagingLock.class)).thenReturn(query);
        when(query.getSingleResult()).thenReturn(messagingLock);
        when(messagingLock.getMessageId()).thenReturn(messageId);
        when(messagingLock.getSendAttempts()).thenReturn(sendAttempts);
        when(messagingLock.getSendAttemptsMax()).thenReturn(sendAttemptsMax);
        when(messagingLock.getStaled()).thenReturn(date);
        when(dateUtil.getUtcDate()).thenReturn(new Date());
    }
}
