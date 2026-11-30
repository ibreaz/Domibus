package eu.domibus.core.ebms3.sender;

import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.MessageStatusEntity;
import eu.domibus.api.model.PartyInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.core.message.TestMessageValidator;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.splitandjoin.SourceMessageSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MessageSenderServiceTest {

    private static final String MESSAGE_ID = "send-message@domibus.eu";
    private static final long MESSAGE_ENTITY_ID = 123L;

    @InjectMocks
    private MessageSenderService messageSenderService;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private MessageSenderFactory messageSenderFactory;

    @Mock
    private TestMessageValidator testMessageValidator;

    @Mock
    private MessageSender messageSender;

    @AfterEach
    void clearMDCContext() {
        UserMessageDefaultService.clearMDCContext();
    }

    @Test
    void missingMessageLogDoesNotSend() {
        assertThrows(MessageNotFoundException.class,
                () -> messageSenderService.sendUserMessage(MESSAGE_ID, MESSAGE_ENTITY_ID));

        verifyNoInteractions(messageSenderFactory, testMessageValidator, messageSender);
    }

    @Test
    void missingUserMessageDoesNotSend() {
        when(userMessageLogDao.findByEntityIdWithUserMessage(MESSAGE_ENTITY_ID))
                .thenReturn(new UserMessageLog());

        assertThrows(MessageNotFoundException.class,
                () -> messageSenderService.sendUserMessage(MESSAGE_ID, MESSAGE_ENTITY_ID));

        verifyNoInteractions(messageSenderFactory, testMessageValidator, messageSender);
    }

    @ParameterizedTest
    @EnumSource(value = MessageStatus.class, names = {"SEND_ENQUEUED", "WAITING_FOR_RETRY"})
    void sendsOrdinaryMessageInAllowedStatus(MessageStatus status) {
        UserMessageLog userMessageLog = prepareMessage(status, messageSender);

        messageSenderService.sendUserMessage(MESSAGE_ID, MESSAGE_ENTITY_ID);

        verify(messageSender).sendMessage(userMessageLog.getUserMessage(), userMessageLog);
    }

    @Test
    void sendsSourceMessageReadyToPull() {
        SourceMessageSender sourceMessageSender = mock(SourceMessageSender.class);
        UserMessageLog userMessageLog = prepareMessage(MessageStatus.READY_TO_PULL, sourceMessageSender);

        messageSenderService.sendUserMessage(MESSAGE_ID, MESSAGE_ENTITY_ID);

        verify(sourceMessageSender).sendMessage(userMessageLog.getUserMessage(), userMessageLog);
    }

    @Test
    void doesNotSendOrdinaryMessageReadyToPull() {
        prepareMessage(MessageStatus.READY_TO_PULL, messageSender);

        messageSenderService.sendUserMessage(MESSAGE_ID, MESSAGE_ENTITY_ID);

        verify(messageSender, never()).sendMessage(any(), any());
    }

    private UserMessageLog prepareMessage(MessageStatus status, MessageSender sender) {
        UserMessage userMessage = new UserMessage();
        userMessage.setEntityId(MESSAGE_ENTITY_ID);
        userMessage.setMessageId(MESSAGE_ID);
        userMessage.setPartyInfo(new PartyInfo());

        UserMessageLog userMessageLog = new UserMessageLog();
        userMessageLog.setUserMessage(userMessage);
        MessageStatusEntity messageStatus = new MessageStatusEntity();
        messageStatus.setMessageStatus(status);
        userMessageLog.setMessageStatus(messageStatus);
        when(userMessageLogDao.findByEntityIdWithUserMessage(MESSAGE_ENTITY_ID)).thenReturn(userMessageLog);
        when(messageSenderFactory.getMessageSender(userMessage)).thenReturn(sender);
        when(sender.getAllowedStatusesForSending()).thenCallRealMethod();
        return userMessageLog;
    }
}
