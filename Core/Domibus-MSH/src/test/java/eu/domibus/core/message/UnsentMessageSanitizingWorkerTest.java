package eu.domibus.core.message;

import eu.domibus.api.exceptions.DomibusDateTimeException;
import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.UserMessageLogDto;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.pmode.provider.PModeProvider;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MESSAGES_STUCK_MAX_COUNT;
import static java.util.concurrent.TimeUnit.MINUTES;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UnsentMessageSanitizingWorkerTest {

    @Mock
    private AuthUtils authUtils;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private UserMessageDefaultService userMessageService;

    @Mock
    private DateUtil dateUtil;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private DomainService domainService;

    @Mock
    protected TsidUtil tsidUtil;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DatabaseUtil databaseUtil;

    @Mock
    private EventService eventService;

    @InjectMocks
    private UnsentMessageSanitizingWorker unsentMessageSanitizingWorker;

    @Mock
    private UserMessageLogDefaultService userMessageLogService;

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void testSanitize_AcknowledgedMessage() {
        final ZonedDateTime currentDateTime = ZonedDateTime.of(2023, 12, 1, 20, 1, 0, 0, ZoneOffset.UTC);
        final Date delayedDate = Date.from(currentDateTime.minusMinutes(360).toInstant());
        final long maxEntityId = 23_12_01_13_9999999999L;
        Date acknowledgedDate = new Date();
        final List<UserMessageLogDto> unsentMessageDtos = Arrays.asList(
                new UserMessageLogDto(111L, "msg1", "testBackend", acknowledgedDate, MessageStatus.WAITING_FOR_RETRY)
        );

        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES)).thenReturn(360);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGES_STUCK_MAX_COUNT)).thenReturn(1000);
        when(domibusPropertyProvider.getIntegerProperty("domibus.msh.retry.timeoutDelay")).thenReturn(10);
        when(pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH)).thenReturn(60);
        when(tsidUtil.createMinEntityId(70)).thenReturn(0L);
        when(dateUtil.getDateMinutesAgo(360)).thenReturn(delayedDate);
        when(tsidUtil.createMaxEntityId(420)).thenReturn(maxEntityId);
        when(userMessageLogDao.findUnsentMessageIds(delayedDate, maxEntityId, 1000)).thenReturn(unsentMessageDtos);

        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessage userMessage = mock(UserMessage.class);
        when(userMessageLogDao.findByEntityId(111L)).thenReturn(userMessageLog);
        when(userMessageDao.findByEntityId(111L)).thenReturn(userMessage);

        unsentMessageSanitizingWorker.sanitize(() -> false);

        verify(userMessageLogService).setMessageAsAcknowledged(userMessage, userMessageLog);
        verify(userMessageService, never()).sendEnqueuedOrWaitingMessage(anyString(), anyLong());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSanitize() {
        final ZonedDateTime currentDateTime = ZonedDateTime.of(2023, 12, 1, 20, 1, 0, 0, ZoneOffset.UTC);
        final Date delayedDate = Date.from(currentDateTime.minusMinutes(360).toInstant());
        final long maxEntityId = 23_12_01_13_9999999999L;
        final List<UserMessageLogDto> unsentMessageDtos = Arrays.asList(new UserMessageLogDto(111L, "7b2736d0-69f8-48de-ac7a-d4bd76ac78c1", MSHRole.SENDING), new UserMessageLogDto(112L, "7b2736d0-69f8-48de-ac7a-d4bd76ac78c2", MSHRole.SENDING));
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES)).thenReturn(360);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_MESSAGES_STUCK_MAX_COUNT)).thenReturn(1000);
        when(domibusPropertyProvider.getIntegerProperty("domibus.msh.retry.timeoutDelay")).thenReturn(10);
        when(pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH)).thenReturn(60);
        when(tsidUtil.createMinEntityId(70)).thenReturn(0L);
        when(dateUtil.getDateMinutesAgo(360)).thenReturn(delayedDate);
        when(tsidUtil.createMaxEntityId(420)).thenReturn(maxEntityId);
        when(userMessageLogDao.findUnsentMessageIds(delayedDate, maxEntityId, 1000 /* maxMessageCount */)).thenReturn(unsentMessageDtos);
//        when(userMessageService.sendEnqueuedOrWaitingMessage(eq("7b2736d0-69f8-48de-ac7a-d4bd76ac78c1"), anyLong())).thenThrow(new UserMessageException("TEST"));

        unsentMessageSanitizingWorker.sanitize(() -> false);
        verify(userMessageService).sendEnqueuedOrWaitingMessage(eq("7b2736d0-69f8-48de-ac7a-d4bd76ac78c2"), anyLong());
    }

    @Test
    public void testSanitize_DateTimeException() {

        when(dateUtil.getDateMinutesAgo(anyInt())).thenThrow(new DomibusDateTimeException(""));

        unsentMessageSanitizingWorker.sanitize(() -> false);
        verify(tsidUtil, never()).createMaxEntityId(anyInt());
        verify(userMessageLogDao, never()).findUnsentMessageIds(any(Date.class), anyLong(), anyInt());
        verify(userMessageService, never()).sendEnqueuedOrWaitingMessage(anyString(), anyLong());
        verify(domibusPropertyProvider).getIntegerProperty(DOMIBUS_MESSAGES_STUCK_IGNORE_RECENT_MINUTES);

        verify(pModeProvider).getMaxRetryTimeout(ProcessingType.PUSH);
    }
}
