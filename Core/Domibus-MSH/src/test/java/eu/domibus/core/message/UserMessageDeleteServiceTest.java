package eu.domibus.core.message;

import eu.domibus.api.model.*;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.acknowledge.MessageAcknowledgementDao;
import eu.domibus.core.message.attempt.MessageAttemptDao;
import eu.domibus.core.message.nonrepudiation.SignalMessageRawEnvelopeDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import mockit.*;
import mockit.integration.junit4.JMockit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.transaction.PlatformTransactionManager;

import javax.persistence.EntityManager;
import java.util.Date;

/**
 * @author Cosmin Baciu, Soumya
 * @since 3.3
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "unchecked", "ConstantConditions"})
@RunWith(JMockit.class)
public class UserMessageDeleteServiceTest {

    public static final String MESSAGE_ID = "1000";

    @Tested
    UserMessageDeleteServiceImpl userMessageDeleteService;

    @Injectable
    private BackendNotificationService backendNotificationService;

    @Injectable
    private UserMessageLogDao userMessageLogDao;

    @Injectable
    private UserMessageLogDefaultService userMessageLogService;

    @Injectable
    private UserMessageServiceHelper userMessageServiceHelper;

    @Injectable
    private SignalMessageDao signalMessageDao;

    @Injectable
    private SignalMessageLogDao signalMessageLogDao;

    @Injectable
    private SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao;

    @Injectable
    protected PartInfoService partInfoService;

    @Injectable
    protected ReceiptDao receiptDao;

    @Injectable
    protected UserMessageDao userMessageDao;

    @Injectable
    protected MessageAttemptDao messageAttemptDao;

    @Injectable
    protected ErrorLogService errorLogService;

    @Injectable
    protected MessageAcknowledgementDao messageAcknowledgementDao;

    @Injectable
    protected UserMessageRawEnvelopeDao userMessageRawEnvelopeDao;

    @Injectable
    private PlatformTransactionManager transactionManager;

    @Injectable
    EntityManager em;

    @Test
    public void testDeleteMessaged(@Injectable UserMessageLog userMessageLog,
                                   @Injectable UserMessage userMessage) {
        final String messageId = "1";

        new Expectations() {{
            backendNotificationService.notifyMessageDeleted(userMessage, userMessageLog);
        }};

        userMessageDeleteService.deleteMessage(messageId, MSHRole.SENDING);

        new Verifications() {{
            backendNotificationService.notifyMessageDeleted(userMessage, userMessageLog);
        }};
    }

    @Test
    public void marksTheUserMessageAsDeleted(@Injectable UserMessage userMessage,
                                             @Injectable UserMessageLog userMessageLog,
                                             @Injectable SignalMessage signalMessage) {
        final String messageId = "1";

        new Expectations() {{
            userMessageLogDao.findByMessageIdSafely(messageId, MSHRole.SENDING);
            result = userMessageLog;

            signalMessageDao.findByUserMessageIdWithUserMessage(messageId, MSHRole.SENDING);
            result = signalMessage;

            signalMessage.getUserMessage();
            result = userMessage;

        }};

        userMessageDeleteService.deleteMessage(messageId, MSHRole.SENDING);

        new FullVerifications() {{
            userMessageLog.setDeleted((Date) any);
            userMessageLogService.setMessageAsDeleted(userMessage, userMessageLog);
            userMessageLogService.setSignalMessageAsDeleted(signalMessage);
            userMessageLog.getMessageStatus();
            backendNotificationService.notifyMessageDeleted(userMessage, userMessageLog);
            times = 1;

            partInfoService.clearPayloadData(userMessage.getEntityId());
        }};
    }

    @Test
    public void marksTheUserMessageAsDeleted_emptySignal(@Injectable UserMessage userMessage,
                                                         @Injectable UserMessageLog userMessageLog) {
        final String messageId = "1";

        new Expectations() {{
            userMessageLogDao.findByMessageIdSafely(messageId, MSHRole.SENDING);
            result = userMessageLog;

            signalMessageDao.findByUserMessageIdWithUserMessage(messageId, MSHRole.SENDING);
            result = null;

            userMessageLog.getUserMessage();
            result = userMessage;

            userMessageLog.getMessageStatus();
            result = MessageStatus.DOWNLOADED;

        }};

        userMessageDeleteService.deleteMessage(messageId, MSHRole.SENDING);

        new FullVerifications() {{
            partInfoService.clearPayloadData(userMessage.getEntityId());
            times = 1;

            userMessageLog.setDeleted((Date) any);
            times = 1;

            backendNotificationService.notifyMessageDeleted(userMessage, userMessageLog);
            times = 1;

            userMessageLogService.setMessageAsDeleted(userMessage, userMessageLog);
            times = 1;

            userMessageLogService.setSignalMessageAsDeleted((SignalMessage) null);
            times = 1;

        }};
    }

}
