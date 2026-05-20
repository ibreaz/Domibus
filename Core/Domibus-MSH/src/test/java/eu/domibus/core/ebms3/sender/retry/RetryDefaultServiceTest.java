
package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.pull.MessagingLockDao;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Ioana Dragusanu,
 * @author Catalin Enache
 * @author Cosmin Baciu
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RetryDefaultServiceTest {

    public static final String MESSAGE_ID_1 = "queued123@domibus.eu";
    public static final String MESSAGE_ID_2 = "queued456@domibus.eu";
    public static final String MESSAGE_ID_3 = "queued789@domibus.eu";

    private static List<String> QUEUED_MESSAGEIDS = Arrays.asList(MESSAGE_ID_1, MESSAGE_ID_2, MESSAGE_ID_3);

    @InjectMocks
    private RetryDefaultService retryService;

    @Mock
    TsidUtil tsidUtil;

    @Mock
    DateUtil dateUtil;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    UserMessageDefaultService userMessageService;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private PullMessageService pullMessageService;

    @Mock
    private MessagingLockDao messagingLockDao;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    UpdateRetryLoggingService updateRetryLoggingService;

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
        List<Long> retryMessageIds = Arrays.asList(123L, 456L, 789L);
        when(pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH)).thenReturn(12);
        when(userMessageLogDao.findRetryMessages(anyLong(), anyLong(), anyInt())).thenReturn(new ArrayList<>(retryMessageIds));

        List<Long> result = retryService.getMessagesNotAlreadyScheduled();
        assertEquals(3, result.size());

        assertEquals(result, retryMessageIds);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void doEnqueueMessageWithExpiredMessage(@Mock UserMessageLog userMessageLog,
            @Mock ProcessingType processingType,
            @Mock LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;


        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setSourceMessage(false);
        when(userMessageService.getMessageEntity(messageEntityId)).thenReturn(userMessage);
        when(userMessageLogDao.findByEntityId(messageEntityId)).thenReturn(userMessageLog);
        when(userMessageLog.getMessageStatus()).thenReturn(eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY);
        when(updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration)).thenReturn(false);
        when(updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration)).thenReturn(true);
        when(userMessageLogDao.findByEntityId(messageEntityId)).thenReturn(userMessageLog);
        when(userMessageLog.getProcessingType()).thenReturn(processingType);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, processingType)).thenReturn(new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "leg"));
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        when(userMessageLog.getScheduled()).thenReturn(null);

        retryService.doEnqueueMessage(messageEntityId);
        verify(userMessageService, never()).scheduleSending(userMessage, userMessageLog);
    }

    @Test
    public void doEnqueueMessage(@Mock UserMessageLog userMessageLog,
            @Mock LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setSourceMessage(false);
        when(userMessageService.getMessageEntity(messageEntityId)).thenReturn(userMessage);
        when(userMessageLog.getMessageStatus()).thenReturn(eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY);
        when(updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration)).thenReturn(false);
        when(updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration)).thenReturn(false);
        when(userMessageLogDao.findByEntityId(messageEntityId)).thenReturn(userMessageLog);
        when(userMessageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "leg"));
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        when(userMessageLog.getScheduled()).thenReturn(null);

        retryService.doEnqueueMessage(messageEntityId);
        verify(userMessageService).scheduleSending(userMessage, userMessageLog);
    }

}
