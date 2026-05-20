package eu.domibus.ext.delegate.services.usermessage;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.usermessage.domain.*;
import eu.domibus.core.spi.validation.UserMessageValidatorSpi;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.messaging.MessageNotFoundException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Date;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserMessageServiceDelegateTest {

    public static final String FINAL_RECIPIENT = "finalRecipient";
    @InjectMocks
    UserMessageServiceDelegate userMessageServiceDelegate;

    @Mock
    UserMessageService userMessageService;

    @Mock
    DomibusExtMapper domibusExtMapper;

    @Mock
    UserMessageSecurityService userMessageSecurityService;

    @Mock
    UserMessageValidatorSpi userMessageValidatorSpi;

    public static final String MESSAGE_ID = "messageId";

    @Test
    public void testGetMessageSuccess() throws MessageNotFoundException {
        // Given
        final String messageId = "messageId";

        final UserMessage userMessage = new UserMessage();
        final MessageInfo messageInfo = new MessageInfo();
        messageInfo.setMessageId(messageId);
        messageInfo.setRefToMessageId("refToMessageId");
        messageInfo.setTimestamp(new Date());
        userMessage.setMessageInfo(messageInfo);
        CollaborationInfo collaborationInfo = new CollaborationInfo();
        collaborationInfo.setAction("action");
        AgreementRef agreementRef = new AgreementRef();
        agreementRef.setPmode("pmode");
        agreementRef.setType("type");
        agreementRef.setValue("value");
        collaborationInfo.setAgreementRef(agreementRef);
        collaborationInfo.setConversationId("conversationId");
        Service service = new Service();
        service.setType("type");
        service.setValue("value");
        collaborationInfo.setService(service);
        userMessage.setCollaborationInfo(collaborationInfo);
        when(userMessageService.getMessage(messageId, MSHRole.RECEIVING)).thenReturn(userMessage);


        // When
        userMessageServiceDelegate.getMessage(messageId, eu.domibus.common.MSHRole.RECEIVING);
        verify(userMessageService).getMessage(messageId, MSHRole.RECEIVING);
        verify(domibusExtMapper).userMessageToUserMessageDTO(userMessage);
        verify(userMessageSecurityService).checkMessageAuthorization(messageId, MSHRole.RECEIVING);
    }

    @Test
    public void testGetMessageException() {
        // Given
        final MessageNotFoundException notFoundException = new MessageNotFoundException(MESSAGE_ID);
        when(userMessageService.getMessage(MESSAGE_ID, MSHRole.RECEIVING)).thenThrow(notFoundException);

        // When
        try {
            userMessageServiceDelegate.getMessage(MESSAGE_ID, eu.domibus.common.MSHRole.RECEIVING);
            Assertions.fail();
        } catch (MessageNotFoundException e) {
            // Then
            Assertions.assertSame(notFoundException, e);
        }

    }

    @Test
    public void testGetMessage_null() throws MessageNotFoundException {

        when(userMessageService.getMessage(MESSAGE_ID, MSHRole.RECEIVING)).thenReturn(null);

        UserMessageDTO message = null;
        try {
            message = userMessageServiceDelegate.getMessage(MESSAGE_ID, eu.domibus.common.MSHRole.RECEIVING);
            Assertions.fail();
        } catch (MessageNotFoundException e) {
            //OK
        }
        Assertions.assertNull(message);
        verify(userMessageSecurityService).checkMessageAuthorization(MESSAGE_ID, MSHRole.RECEIVING);
    }

    @Test
    public void getFinalRecipient() {

        when(userMessageService.getFinalRecipient(MESSAGE_ID, MSHRole.RECEIVING)).thenReturn(FINAL_RECIPIENT);

        String finalRecipient = userMessageServiceDelegate.getFinalRecipient(MESSAGE_ID, eu.domibus.common.MSHRole.RECEIVING);
        Assertions.assertEquals(FINAL_RECIPIENT, finalRecipient);
        verify(userMessageSecurityService).checkMessageAuthorizationWithUnsecureLoginAllowed(MESSAGE_ID, MSHRole.RECEIVING);
        verify(userMessageService).getFinalRecipient(MESSAGE_ID, MSHRole.RECEIVING);
    }

//    @Test
//    public void getUserMessageEnvelope() {
//        new Expectations() {{
//            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(MESSAGE_ID, MSHRole.RECEIVING);
//
//            userMessageService.getUserMessageEnvelope(MESSAGE_ID, MSHRole.RECEIVING);
//            times = 1;
//            result = FINAL_RECIPIENT;
//        }};
//
//        String finalRecipient = userMessageServiceDelegate.getUserMessageEnvelope(MESSAGE_ID, eu.domibus.common.MSHRole.RECEIVING);
//        Assertions.assertEquals(FINAL_RECIPIENT, finalRecipient);
//        new FullVerifications() {{
//            userMessageSecurityService.checkMessageAuthorization(MESSAGE_ID, MSHRole.RECEIVING);
//            times = 1;
//        }};
//    }

    @Test
    public void getSignalMessageEnvelope() {

        when(userMessageService.getSignalMessageEnvelope(MESSAGE_ID, MSHRole.RECEIVING)).thenReturn(FINAL_RECIPIENT);

        String finalRecipient = userMessageServiceDelegate.getSignalMessageEnvelope(MESSAGE_ID, eu.domibus.common.MSHRole.RECEIVING);
        Assertions.assertEquals(FINAL_RECIPIENT, finalRecipient);
        verify(userMessageSecurityService).checkMessageAuthorization(MESSAGE_ID, MSHRole.RECEIVING);
        verify(userMessageService).getSignalMessageEnvelope(MESSAGE_ID, MSHRole.RECEIVING);
    }
}
