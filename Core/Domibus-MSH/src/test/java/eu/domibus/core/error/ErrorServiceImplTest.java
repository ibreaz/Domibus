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
import mockit.Expectations;
import mockit.FullVerifications;
import mockit.Injectable;
import mockit.Tested;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ERRORLOG_CLEANER_BATCH_SIZE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ERRORLOG_CLEANER_OLDER_DAYS;

/**
 * @author Catalin Enache
 * @since 5.0
 */
@ExtendWith(JMockitExtension.class)
public class ErrorServiceImplTest {

    @Tested
    ErrorLogServiceImpl errorService;

    @Injectable
    private ErrorLogDao errorLogDao;

    @Injectable
    protected ErrorLogEntryTruncateUtil errorLogEntryTruncateUtil;

    @Injectable
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    protected MshRoleDao mshRoleDao;

    @Injectable
    protected UserMessageDao userMessageDao;

    @Test
    public void deleteErrorLogWithoutMessageIds() {
        final int days = 10;
        final int batchSize = 1000;
        new Expectations() {{
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_ERRORLOG_CLEANER_OLDER_DAYS);
            result = days;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_ERRORLOG_CLEANER_BATCH_SIZE);
            result = batchSize;
        }};

        errorService.deleteErrorLogWithoutMessageIds();

        new FullVerifications() {{
            int daysActual, batchSizeActual;
            errorLogDao.deleteErrorLogsWithoutUserMessageOlderThan(daysActual = withCapture(), batchSizeActual = withCapture());
            Assertions.assertEquals(days, daysActual);
            Assertions.assertEquals(batchSize, batchSizeActual);
        }};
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

        new Expectations(){{
            errorLogDao.getErrorsForMessage("MESS_ID", MSHRole.RECEIVING);
            result = list;
        }};

        List<? extends ErrorResult> result = errorService.getErrors("MESS_ID", MSHRole.RECEIVING);

        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals(errorLogEntry.getErrorCode(), result.get(0).getErrorCode().getErrorCodeName());
        Assertions.assertEquals(errorLogEntry.getErrorDetail(), result.get(0).getErrorDetail());
    }

    @Test
    public void createErrorLogFromEbms3MessagingDoesNotKeepUserMessageAssociation() {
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

        new Expectations() {{
            mshRoleDao.findOrCreate(MSHRole.RECEIVING);
            result = mshRole;

            errorLogEntryTruncateUtil.truncate((ErrorLogEntry) any);
        }};

        errorService.createErrorLog(ebms3Messaging, MSHRole.RECEIVING, userMessage);

        new FullVerifications() {{
            ErrorLogEntry capturedEntry;
            errorLogDao.create(capturedEntry = withCapture());
            Assertions.assertNotSame(userMessage, capturedEntry.getUserMessage());
            Assertions.assertEquals(UserMessage.DEFAULT_USER_MESSAGE_ID_PK, capturedEntry.getUserMessage().getEntityId());
            Assertions.assertEquals("receiver root cause", capturedEntry.getErrorDetail());
            Assertions.assertEquals("msg-in-error", capturedEntry.getMessageInErrorId());
            Assertions.assertEquals("signal-id", capturedEntry.getErrorSignalMessageId());
            Assertions.assertEquals(MSHRole.RECEIVING, capturedEntry.getMshRole());
        }};
    }
}
