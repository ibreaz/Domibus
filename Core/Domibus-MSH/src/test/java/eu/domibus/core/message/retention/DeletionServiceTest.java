package eu.domibus.core.message.retention;

import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartInfoDto;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.UserMessageLogDto;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.ReceiptDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.acknowledge.MessageAcknowledgementDao;
import eu.domibus.core.message.attempt.MessageAttemptDao;
import eu.domibus.core.message.nonrepudiation.SignalMessageRawEnvelopeDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.api.model.UserMessageDeletionDto;
import org.hibernate.Session;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static eu.domibus.core.message.UserMessageDefaultService.BATCH_SIZE;
import static org.mockito.Mockito.*;

/**
 * @author François Gautier
 * @since 5.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class DeletionServiceTest {


    public static final String MESSAGE_ID = "1000";

    @InjectMocks
    UserMessageDeletionService deletionService;

    @Mock
    private SignalMessageLogDao signalMessageLogDao;

    @Mock
    private SignalMessageDao signalMessageDao;

    @Mock
    private BackendNotificationService backendNotificationService;

    @Mock
    protected PartInfoService partInfoService;

    @Mock
    private MessageAttemptDao messageAttemptDao;

    @Mock
    private ErrorLogService errorLogService;

    @Mock
    private MessageAcknowledgementDao messageAcknowledgementDao;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    private SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao;

    @Mock
    private UserMessageRawEnvelopeDao userMessageRawEnvelopeDao;

    @Mock
    private ReceiptDao receiptDao;

    @Mock
    UserMessageLogDefaultService userMessageLogDefaultService;

    @Mock
    EntityManager em;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDeleteMessages(@Mock UserMessageLogDto uml1,
            @Mock UserMessageLogDto uml2,
            @Mock Session session,
            @Mock UserMessageLog userMessageLog) {
        List<UserMessageLogDto> userMessageLogDtos = Arrays.asList(uml1, uml2);
        List<PartInfoDto> filenames = new ArrayList<>();
        filenames.add(new PartInfoDto(1L, "file1", null));
        when(uml1.getMessageId()).thenReturn("abc");
        when(uml2.getMessageId()).thenReturn("def");
        when(uml1.getEntityId()).thenReturn(1L);
        when(uml2.getEntityId()).thenReturn(2L);
        when(em.unwrap(Session.class)).thenReturn(session);
        when(partInfoService.findFileSystemPayloadFilenames(anyList())).thenReturn(filenames);
        when(userMessageLogDefaultService.deleteMessageLogs(anyList())).thenReturn(1);
        when(signalMessageLogDao.deleteMessageLogs(anyList())).thenReturn(1);
        when(signalMessageRawEnvelopeDao.deleteMessages(anyList())).thenReturn(1);
        when(receiptDao.deleteReceipts(anyList())).thenReturn(1);
        when(signalMessageDao.deleteMessages(anyList())).thenReturn(1);
        when(userMessageRawEnvelopeDao.deleteMessages(anyList())).thenReturn(1);
        when(messageAttemptDao.deleteAttemptsByMessageIds(anyList())).thenReturn(1);
        when(errorLogService.deleteErrorLogsByMessageIdInError(anyList())).thenReturn(1);
        when(messageAcknowledgementDao.deleteMessageAcknowledgementsByMessageIds(anyList())).thenReturn(1);
        when(userMessageLog.getAsyncNotificationOverride()).thenReturn(true);
        when(userMessageDao.deleteMessages(anyList())).thenReturn(1);

        deletionService.deleteMessages(userMessageLogDtos);
        verify(session).setJdbcBatchSize(BATCH_SIZE);

        verify(userMessageLogDefaultService).findByEntityId(1L);
        verify(userMessageLogDefaultService).findByEntityId(2L);
        verify(backendNotificationService).notifyOfMessageStatusChange(any(UserMessageLog.class), eq(MessageStatus.DELETED), any(Timestamp.class), isNull());
        verify(backendNotificationService).notifyMessageBatchDeleted(anyList());

        verify(partInfoService).deletePayloadFiles(filenames);

        verify(em, times(2)).flush();
    }
}
