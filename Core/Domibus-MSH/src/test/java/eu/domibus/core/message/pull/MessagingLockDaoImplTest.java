package eu.domibus.core.message.pull;

import eu.domibus.api.model.MessageState;
import eu.domibus.api.property.DataBaseEngine;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.util.DateUtil;
import jakarta.persistence.EntityManager;
import jakarta.persistence.ParameterMode;
import jakarta.persistence.StoredProcedureQuery;
import org.hibernate.procedure.ProcedureOutputs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Calendar;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The Oracle path reads the row through a REF CURSOR that Hibernate does not close: it must be closed by the DAO
 * (EDELIVERY-17752, ORA-01000: maximum open cursors exceeded).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MessagingLockDaoImplTest {

    private static final String MPC = "mpc";
    private static final String INITIATOR = "Initiator";
    private static final String MESSAGE_ID = "messageId";

    @Mock
    private DateUtil dateUtil;
    @Mock
    private DomibusConfigurationService domibusConfigurationService;
    @Mock
    private EntityManager entityManager;
    @Mock
    private StoredProcedureQuery query;
    @Mock
    private ProcedureOutputs procedureOutputs;
    @Mock
    private ResultSet resultSet;

    private MessagingLockDaoImpl messagingLockDao;

    private final Date now = new Date();

    @BeforeEach
    void setUp() {
        messagingLockDao = new MessagingLockDaoImpl(dateUtil, domibusConfigurationService);
        ReflectionTestUtils.setField(messagingLockDao, "entityManager", entityManager);
        when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.ORACLE);
        when(dateUtil.getUtcDate()).thenReturn(now);
        when(entityManager.createStoredProcedureQuery("LOCK_MESSAGE_SKIP_BLOCKED")).thenReturn(query);
        when(query.registerStoredProcedureParameter(anyString(), any(), any(ParameterMode.class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.unwrap(ProcedureOutputs.class)).thenReturn(procedureOutputs);
    }

    @Test
    void getNextPullMessageToProcess_rowFound_closesResultSet() throws SQLException {
        when(query.execute()).thenReturn(true);
        when(query.getOutputParameterValue("P_ROW")).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong("ID_PK")).thenReturn(12L);
        when(resultSet.getString("MESSAGE_STATE")).thenReturn(MessageState.READY.name());
        when(resultSet.getString("MESSAGE_ID")).thenReturn(MESSAGE_ID);
        when(resultSet.getInt("SEND_ATTEMPTS")).thenReturn(0);
        when(resultSet.getInt("SEND_ATTEMPTS_MAX")).thenReturn(5);
        when(resultSet.getTimestamp(eq("MESSAGE_STALED"), any(Calendar.class)))
                .thenReturn(new Timestamp(now.getTime() + 60_000));

        PullMessageId pullMessageId = messagingLockDao.getNextPullMessageToProcess(INITIATOR, MPC);

        assertNotNull(pullMessageId);
        assertEquals(MESSAGE_ID, pullMessageId.getMessageId());
        assertEquals(PullMessageState.FIRST_ATTEMPT, pullMessageId.getState());
        verify(query).setParameter("P_INITIATOR", "initiator");
        verify(entityManager).merge(argThat(lock -> lock instanceof MessagingLock
                && ((MessagingLock) lock).getEntityId() == 12L
                && ((MessagingLock) lock).getMessageState() == MessageState.PROCESS));
        verify(resultSet).close();
        verify(procedureOutputs).release();
    }

    @Test
    void getNextPullMessageToProcess_noRow_closesResultSet() throws SQLException {
        when(query.execute()).thenReturn(true);
        when(query.getOutputParameterValue("P_ROW")).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(false);

        assertNull(messagingLockDao.getNextPullMessageToProcess(INITIATOR, MPC));

        verify(resultSet).close();
        verify(procedureOutputs).release();
        verify(entityManager, never()).merge(any());
    }

    @Test
    void getNextPullMessageToProcess_errorWhileReadingRow_closesResultSet() throws SQLException {
        when(query.execute()).thenReturn(true);
        when(query.getOutputParameterValue("P_ROW")).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong("ID_PK")).thenThrow(new SQLException("read error"));

        assertNull(messagingLockDao.getNextPullMessageToProcess(INITIATOR, MPC));

        verify(resultSet).close();
        verify(procedureOutputs).release();
        verify(entityManager, never()).merge(any());
    }

    @Test
    void getNextPullMessageToProcess_noResultSet_releasesOutputs() {
        when(query.execute()).thenReturn(true);
        when(query.getOutputParameterValue("P_ROW")).thenReturn(null);

        assertNull(messagingLockDao.getNextPullMessageToProcess(INITIATOR, MPC));

        verify(procedureOutputs).release();
    }

    @Test
    void getNextPullMessageToProcess_procedureNotSuccessful_releasesOutputs() {
        when(query.execute()).thenReturn(false);

        assertNull(messagingLockDao.getNextPullMessageToProcess(INITIATOR, MPC));

        verify(query, never()).getOutputParameterValue(anyString());
        verify(procedureOutputs).release();
    }
}
