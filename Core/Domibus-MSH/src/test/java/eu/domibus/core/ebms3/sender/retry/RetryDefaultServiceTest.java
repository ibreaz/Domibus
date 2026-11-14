
package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.pull.MessagingLockDao;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.messaging.MessageConstants;
import mockit.Expectations;
import mockit.FullVerifications;
import mockit.Injectable;
import mockit.Tested;
import mockit.Verifications;
import mockit.integration.junit4.JMockit;
import org.junit.Test;
import org.junit.runner.RunWith;

import javax.jms.Queue;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_MAX_MESSAGE_COUNT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_TIMEOUT_DELAY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * @author Ioana Dragusanu,
 * @author Catalin Enache
 * @author Cosmin Baciu
 * @since 4.1
 */
@RunWith(JMockit.class)
public class RetryDefaultServiceTest {

    public static final String MESSAGE_ID_1 = "queued123@domibus.eu";
    public static final String MESSAGE_ID_2 = "queued456@domibus.eu";
    public static final String MESSAGE_ID_3 = "queued789@domibus.eu";

    private static List<String> QUEUED_MESSAGEIDS = Arrays.asList(MESSAGE_ID_1, MESSAGE_ID_2, MESSAGE_ID_3);

    @Tested
    private RetryDefaultService retryService;

    @Injectable
    private BackendNotificationService backendNotificationService;

    @Injectable
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    private Queue sendMessageQueue;

    @Injectable
    private Queue sendLargeMessageQueue;

    @Injectable
    UserMessageDefaultService userMessageService;

    @Injectable
    private UserMessageLogDao userMessageLogDao;

    @Injectable
    private UserMessageDao userMessageDao;

    @Injectable
    private PullMessageService pullMessageService;

    @Injectable
    private JMSManager jmsManager;

    @Injectable
    private UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Injectable
    private MessagingLockDao messagingLockDao;

    @Injectable
    PModeProvider pModeProvider;

    @Injectable
    UpdateRetryLoggingService updateRetryLoggingService;

    @Injectable
    DateUtil dateUtil;

    private List<JmsMessage> getQueuedMessages() {
        List<JmsMessage> jmsMessages = new ArrayList<>();
        for (String messageId : QUEUED_MESSAGEIDS) {
            JmsMessage jmsMessage = new JmsMessage();
            jmsMessage.setProperty(MessageConstants.MESSAGE_ID, messageId);
            jmsMessages.add(jmsMessage);
        }
        return jmsMessages;
    }

    @Test
    public void getMessagesNotAlreadyQueuedWithNoAlreadyQueuedMessagesTest() {
        List<Long> retryMessageIds = Arrays.asList(123L, 456L);
        int maxRetryTimeout = 12;
        int retryTimeoutDelay = 10;
        int maxMessageCount = 1000;

        new Expectations() {{
            pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);
            result = maxRetryTimeout;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_TIMEOUT_DELAY);
            result = retryTimeoutDelay;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_MAX_MESSAGE_COUNT);
            result = maxMessageCount;

            userMessageLogDao.findRetryMessages(anyLong, anyLong, (Date) any, maxMessageCount);
            result = new ArrayList<>(retryMessageIds);
        }};

        ZonedDateTime beforeCall = ZonedDateTime.now(ZoneOffset.UTC);
        List<Long> result = retryService.getMessagesNotAlreadyScheduled();
        ZonedDateTime afterCall = ZonedDateTime.now(ZoneOffset.UTC);

        assertEquals(retryMessageIds, result);

        new Verifications() {{
            Date capturedMinCreationTime;
            userMessageLogDao.findRetryMessages(anyLong, anyLong, capturedMinCreationTime = withCapture(), maxMessageCount);
            times = 1;

            long expectedLowerBoundMs = beforeCall.minusMinutes(maxRetryTimeout + retryTimeoutDelay).toInstant().toEpochMilli();
            long expectedUpperBoundMs = afterCall.minusMinutes(maxRetryTimeout + retryTimeoutDelay).toInstant().toEpochMilli();
            assertTrue(capturedMinCreationTime.getTime() >= expectedLowerBoundMs);
            assertTrue(capturedMinCreationTime.getTime() <= expectedUpperBoundMs);

            userMessageLogDao.findByEntityId(anyLong);
            times = 0;
        }};
    }

    @Test
    public void getMessagesNotAlreadyScheduled_emptyResult() {
        new Expectations() {{
            pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);
            result = 12;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_TIMEOUT_DELAY);
            result = 10;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_MAX_MESSAGE_COUNT);
            result = 1000;

            userMessageLogDao.findRetryMessages(anyLong, anyLong, (Date) any, 1000);
            result = Collections.emptyList();
        }};

        List<Long> result = retryService.getMessagesNotAlreadyScheduled();

        assertTrue(result.isEmpty());
        new Verifications() {{
            userMessageLogDao.findByEntityId(anyLong);
            times = 0;
        }};
    }

    @Test
    public void doEnqueueMessageWithExpiredMessage(@Injectable UserMessage userMessage,
                                                   @Injectable UserMessageLog userMessageLog,
                                                   @Injectable LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;

        new Expectations() {{

            userMessage.getMessageId();
            result = messageId;

            userMessageDao.findByEntityId(messageEntityId);
            result = userMessage;

            userMessageLogDao.findByEntityIdSafely(messageEntityId);
            result = userMessageLog;

            userMessageLog.getMessageStatus();
            result = eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY;

            pModeProvider.getLegConfiguration(userMessage, eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = legConfiguration;

            updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration);
            result = false;

            updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);
            result = true;

            userMessage.isSourceMessage();
            result = false;

            userMessageLog.getScheduled();
            result = Boolean.FALSE;
        }};

        retryService.doEnqueueMessage(messageEntityId);

        new FullVerifications() {{
            userMessageService.scheduleSending(userMessage, userMessageLog);
            times = 0;
        }};
    }

    @Test
    public void doEnqueueMessage(@Injectable UserMessage userMessage,
                                 @Injectable UserMessageLog userMessageLog,
                                 @Injectable LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;

        new Expectations() {{
            userMessage.getMessageId();
            result = messageId;

            userMessageDao.findByEntityId(messageEntityId);
            result = userMessage;

            userMessageLogDao.findByEntityIdSafely(messageEntityId);
            result = userMessageLog;

            userMessageLog.getMessageStatus();
            result = eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY;

            pModeProvider.getLegConfiguration(userMessage, eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = legConfiguration;

            updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration);
            result = false;

            updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);
            result = false;

            userMessageLogDao.findByEntityIdSafely(messageEntityId);
            result = userMessageLog;

            userMessage.isSourceMessage();
            result = false;

            userMessageLog.getScheduled();
            result = Boolean.FALSE;
        }};

        retryService.doEnqueueMessage(messageEntityId);

        new FullVerifications() {{
            userMessageService.scheduleSending(userMessage, userMessageLog);
        }};
    }

}
