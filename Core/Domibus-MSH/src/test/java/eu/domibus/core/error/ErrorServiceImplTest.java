package eu.domibus.core.error;

import eu.domibus.api.ebms3.model.Ebms3Error;
import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MSHRoleEntity;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.ErrorResult;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ERRORLOG_CLEANER_BATCH_SIZE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ERRORLOG_CLEANER_OLDER_DAYS;
import org.mockito.ArgumentCaptor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Catalin Enache
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ErrorServiceImplTest {

    @InjectMocks
    ErrorLogServiceImpl errorService;

    @Mock
    private ErrorLogDao errorLogDao;

    @Mock
    protected ErrorLogEntryTruncateUtil errorLogEntryTruncateUtil;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected MshRoleDao mshRoleDao;

    @Mock
    protected UserMessageDao userMessageDao;

    @Test
    public void deleteErrorLogWithoutMessageIds() {
        final int days = 10;
        final int batchSize = 1000;
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_ERRORLOG_CLEANER_OLDER_DAYS)).thenReturn(days);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_ERRORLOG_CLEANER_BATCH_SIZE)).thenReturn(batchSize);

        errorService.deleteErrorLogWithoutMessageIds();
        ArgumentCaptor<Integer> daysCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Integer> batchCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(errorLogDao).deleteErrorLogsWithoutUserMessageOlderThan(daysCaptor.capture(), batchCaptor.capture());
        Assertions.assertEquals(days, daysCaptor.getValue());
        Assertions.assertEquals(batchSize, batchCaptor.getValue());
    }

    @Test
    public void getErrors() {
        EbMS3Exception ex = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0008)
                .message("MessageId value is too long (over 255 characters)")
                .refToMessageId("MESS_ID")
                .mshRole(MSHRole.RECEIVING)
                .build();
        List<ErrorLogEntry> list = new ArrayList<>();
        ErrorLogEntry errorLogEntry = new ErrorLogEntry(ex);
        MSHRoleEntity mshRole = new MSHRoleEntity();
        mshRole.setRole(MSHRole.RECEIVING);
        errorLogEntry.setMshRole(mshRole);
        list.add(errorLogEntry);
        when(errorLogDao.getErrorsForMessage("MESS_ID", MSHRole.RECEIVING)).thenReturn(list);

        List<? extends ErrorResult> result = errorService.getErrors("MESS_ID", MSHRole.RECEIVING);

        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals(errorLogEntry.getErrorCode(), result.get(0).getErrorCode().getErrorCodeName());
        Assertions.assertEquals(errorLogEntry.getErrorDetail(), result.get(0).getErrorDetail());
    }

    @Test
    public void createErrorLogFromEbms3MessagingKeepsUserMessageAssociation() {
        MSHRoleEntity mshRole = new MSHRoleEntity();
        mshRole.setRole(MSHRole.RECEIVING);
        UserMessage userMessage = new UserMessage();
        userMessage.setEntityId(99L);

        Ebms3Error ebms3Error = new Ebms3Error();
        ebms3Error.setErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003.getCode().getErrorCode().getErrorCodeName());
        ebms3Error.setRefToMessageInError("msg-in-error");
        ebms3Error.setErrorDetail("receiver root cause");

        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId("signal-id");
        messageInfo.setTimestamp(new Date());

        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        signalMessage.setMessageInfo(messageInfo);
        signalMessage.getError().add(ebms3Error);

        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        ebms3Messaging.setSignalMessage(signalMessage);

        when(mshRoleDao.findByValue(MSHRole.RECEIVING)).thenReturn(mshRole);
        // errorLogEntryTruncateUtil.truncate is void — Mockito does nothing by default, no stub needed

        errorService.createErrorLog(ebms3Messaging, MSHRole.RECEIVING, userMessage, "msg-in-error");

        ArgumentCaptor<ErrorLogEntry> capturedEntryCaptor = ArgumentCaptor.forClass(ErrorLogEntry.class);
        verify(errorLogDao).create(capturedEntryCaptor.capture());
        ErrorLogEntry capturedEntry = capturedEntryCaptor.getValue();
        Assertions.assertSame(userMessage, capturedEntry.getUserMessage());
        Assertions.assertEquals("receiver root cause", capturedEntry.getErrorDetail());
        Assertions.assertEquals("msg-in-error", capturedEntry.getMessageInErrorId());
        Assertions.assertEquals("signal-id", capturedEntry.getErrorSignalMessageId());
        Assertions.assertEquals(MSHRole.RECEIVING, capturedEntry.getMshRole());
    }
}
