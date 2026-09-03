package eu.domibus.core.plugin.handler;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.messaging.DuplicateMessageFoundException;
import eu.domibus.api.model.MSHRoleEntity;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.common.ErrorResult;
import eu.domibus.core.error.ErrorLogEntry;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.MessagingService;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.messaging.DuplicateMessageException;
import eu.domibus.messaging.MessageNotFoundException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;

@SuppressWarnings({"ResultOfMethodCallIgnored", "ConstantConditions"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class MessageRetrieverImplTest {
    private static final String MESS_ID = UUID.randomUUID().toString();

    @InjectMocks
    MessageRetrieverImpl messageRetriever;

    @Mock
    protected UserMessageSecurityService userMessageSecurityService;

    @Mock
    protected UserMessageDefaultService userMessageService;

    @Mock
    private MessagingService messagingService;

    @Mock
    private UserMessageLogDefaultService userMessageLogService;

    @Mock
    private ErrorLogService errorLogService;

    @Mock
    protected ApplicationEventPublisher applicationEventPublisher;

    @Mock
    AuthUtils authUtils;

    @Test
    void testDownloadMessageOK(@Mock UserMessage userMessage,
            @Mock UserMessageLog userMessageLog) throws Exception {

        when(userMessageService.getByMessageId(MESS_ID, MSHRole.RECEIVING)).thenReturn(userMessage);

        MSHRoleEntity receivingRole = new MSHRoleEntity();
        receivingRole.setRole(MSHRole.RECEIVING);
        when(userMessage.getMshRole()).thenReturn(receivingRole);

        when(userMessageLogService.findById(anyLong())).thenReturn(userMessageLog);

        when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.RECEIVED);
//        new Expectations() {{
//            userMessageService.getByMessageId(MESS_ID, MSHRole.RECEIVING);
//            result = userMessage;
//            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
//            userMessageLogService.findById(anyLong);
//            result = userMessageLog;
//            userMessageLog.getMessageStatus();
//            result = MessageStatus.RECEIVED;
//        }};

        messageRetriever.downloadMessage(MESS_ID);
        verify(userMessageLogService).setMessageAsDownloaded(userMessage, userMessageLog);

//        new Verifications() {{
//            userMessageLogService.setMessageAsDownloaded(userMessage, userMessageLog);
//            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
//            times = 1;
//        }};
    }

    @Test
    void testDownloadMessageOK_RetentionNonZero(@Mock UserMessage userMessage,
            @Mock final UserMessageLog messageLog) throws Exception {

        when(userMessageService.getByMessageId(MESS_ID, MSHRole.RECEIVING)).thenReturn(userMessage);

        MSHRoleEntity receivingRole = new MSHRoleEntity();
        receivingRole.setRole(MSHRole.RECEIVING);
        when(userMessage.getMshRole()).thenReturn(receivingRole);

        when(userMessageLogService.findById(anyLong())).thenReturn(messageLog);

        when(messageLog.getMessageStatus()).thenReturn(MessageStatus.RECEIVED);
//        new Expectations(messageRetriever) {{
//            userMessageService.getByMessageId(MESS_ID, MSHRole.RECEIVING);
//            result = userMessage;
//            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
//
//            userMessageLogService.findById(anyLong);
//            result = messageLog;
//
//            messageLog.getMessageStatus();
//            result = MessageStatus.RECEIVED;
//
//        }};
        messageRetriever.downloadMessage(MESS_ID);
        verify(userMessageLogService).setMessageAsDownloaded(userMessage, messageLog);
//        new Verifications() {{
//            userMessageLogService.setMessageAsDownloaded(userMessage, messageLog);
//            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
//            times = 1;
//        }};
    }

    @Test
    void testDownloadMessageNoMsgFound() {

        when(userMessageService.getByMessageId(MESS_ID, MSHRole.RECEIVING)).thenThrow(new eu.domibus.messaging.MessageNotFoundException(MESS_ID));

        try {
            messageRetriever.downloadMessage(MESS_ID);
            Assertions.fail("It should throw " + MessageNotFoundException.class.getCanonicalName());
        } catch (eu.domibus.messaging.MessageNotFoundException mnfEx) {
            //OK
        }
        verify(userMessageLogService, never()).findById(anyLong());
    }

    @Test
    void testGetErrorsForMessageOk(@Mock ErrorLogEntry errorLogEntry, @Mock UserMessage userMessage) throws MessageNotFoundException, DuplicateMessageException {
        List<ErrorLogEntry> list = new ArrayList<>();
        list.add(errorLogEntry);
        when(errorLogService.getErrorsForMessage(MESS_ID)).thenReturn(list);

        final List<? extends ErrorResult> results = messageRetriever.getErrorsForMessage(MESS_ID);
        Assertions.assertNotNull(results);
        verify(userMessageSecurityService).checkMessageAuthorizationWithUnsecureLoginAllowed(MESS_ID);

        verify(errorLogService).convert(errorLogEntry);

    }

    @Test
    void testGetErrorsForMessageOk_Exception(@Mock ErrorLogEntry errorLogEntry, @Mock UserMessageLog userMessageLog) {

        doThrow(new DuplicateMessageFoundException(MESS_ID))
                .when(userMessageSecurityService).checkMessageAuthorizationWithUnsecureLoginAllowed(MESS_ID);

        Assertions.assertThrows(DuplicateMessageException.class, () -> messageRetriever.getErrorsForMessage(MESS_ID));
        verify(errorLogService, never()).convert(errorLogEntry);

    }

    @Test
    void testGetErrorsForMessageOk_NotFound(@Mock ErrorLogEntry errorLogEntry, @Mock UserMessageLog userMessageLog) throws MessageNotFoundException, DuplicateMessageException {
        List<ErrorLogEntry> list = new ArrayList<>();
        list.add(errorLogEntry);
//        when(userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(MESS_ID)).thenThrow(new eu.domibus.api.messaging.MessageNotFoundException(MESS_ID));
        when(errorLogService.getErrorsForMessage(MESS_ID)).thenReturn(list);

        final List<? extends ErrorResult> results = messageRetriever.getErrorsForMessage(MESS_ID);
        verify(errorLogService).convert(errorLogEntry);
        Assertions.assertNotNull(results);

    }

    @Test
    void browseMessage(@Mock UserMessage userMessage) throws MessageNotFoundException {
        String messageId = "123";
        when(userMessageService.getByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(userMessage);

        messageRetriever.browseMessage(messageId);
        verify(messagingService).getSubmission(userMessage);
    }

}
