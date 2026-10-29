package eu.domibus.core.ebms3.receiver.handler;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3UserMessage;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.ws.attachment.AttachmentCleanupService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageHandlerService;
import eu.domibus.core.message.UserMessagePayloadService;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.test.common.SpanRecorderExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.xml.soap.SOAPMessage;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Checks the OpenTelemetry spans created while an incoming user message is handled.
 */
@ExtendWith(MockitoExtension.class)
class IncomingUserMessageHandlerSpanTest {

    @RegisterExtension
    final SpanRecorderExtension spanRecorder = new SpanRecorderExtension();

    @Mock
    AttachmentCleanupService attachmentCleanupService;

    @Mock
    AuthorizationServiceImpl authorizationService;

    @Mock
    UserMessageValidatorSpiService userMessageValidatorSpiService;

    @Mock
    MshRoleDao mshRoleDao;

    @Mock
    UserMessagePayloadService userMessagePayloadService;

    @Mock
    Ebms3Converter ebms3Converter;

    @Mock
    MessageUtil messageUtil;

    @Mock
    UserMessageHandlerService userMessageHandlerService;

    @Mock
    SOAPMessage request;

    @Mock
    Ebms3Messaging ebms3Messaging;

    @Mock
    Ebms3UserMessage ebms3UserMessage;

    @Mock
    SecurityProfile securityProfile;

    @InjectMocks
    IncomingUserMessageHandler incomingUserMessageHandler;

    @Test
    void processMessage_createsInboundValidateSpan_whenUserMessageIsValidatedAndAuthorized() throws Exception {
        // given
        incomingUserMessageHandler.ebms3Converter = ebms3Converter;
        incomingUserMessageHandler.messageUtil = messageUtil;
        incomingUserMessageHandler.userMessageHandlerService = userMessageHandlerService;
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("incoming-message-id");
        when(ebms3Messaging.getUserMessage()).thenReturn(ebms3UserMessage);
        when(ebms3Converter.convertFromEbms3(ebms3UserMessage)).thenReturn(userMessage);
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("agreement", "sender", "receiver", "service", "action", "leg");

        // when
        incomingUserMessageHandler.processMessage(securityProfile, exchangeConfig, ProcessingType.PUSH, request, ebms3Messaging);

        // then
        assertTrue(spanRecorder.getSpanNames().contains(SpanNames.INBOUND_VALIDATE), "validate span created");
        verify(authorizationService).authorizeUserMessage(request, userMessage, securityProfile);
    }
}
