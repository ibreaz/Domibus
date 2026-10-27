package eu.domibus.plugin.ws.webservice;

import eu.domibus.common.MSHRole;
import eu.domibus.common.MessageStatus;
import eu.domibus.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.MessageInfo;
import eu.domibus.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.UserMessage;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.*;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogService;
import eu.domibus.plugin.ws.connector.WSPluginImpl;
import eu.domibus.plugin.ws.generated.*;
import eu.domibus.plugin.ws.generated.body.*;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.Messaging;
import eu.domibus.plugin.ws.message.WSMessageLogService;
import eu.domibus.plugin.ws.property.WSPluginPropertyManager;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.handler.MessageSubmitResult;
import jakarta.xml.ws.Holder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static eu.domibus.plugin.ws.property.WSPluginPropertyManager.PROP_LIST_REPUSH_MESSAGES_MAXCOUNT;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Cosmin Baciu
 * @since 4.0.2
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
public class WebServicePluginImplTest {

    public static final String MESSAGE_ID = "messageId";

    @InjectMocks
    private WebServiceImpl webServicePlugin;

    @Mock
    private MessageAcknowledgeExtService messageAcknowledgeExtService;

    @Mock
    private WSBackendMessageLogService wsBackendMessageLogService;

    @Mock
    protected WebServiceExceptionFactory webServicePluginExceptionFactory;

    @Mock
    protected WSMessageLogService wsMessageLogService;

    @Mock
    private DomainContextExtService domainContextExtService;

    @Mock
    protected WSPluginPropertyManager wsPluginPropertyManager;

    @Mock
    private AuthenticationExtService authenticationExtService;

    @Mock
    protected MessageExtService messageExtService;

    @Mock
    private WSPluginImpl wsPlugin;

    @Mock
    private DateExtService dateUtil;

    @Mock
    WSPluginDateUtil wsPluginDateUtil;

    @Mock
    MessageSubmitResult messageSubmitResult;

    @BeforeEach
    void injectDateUtil() {
        ReflectionTestUtils.setField(webServicePlugin, "wsPluginDateUtil", wsPluginDateUtil);
    }

    @Mock SubmitRequest submitRequest;
    @Mock LargePayloadType payload1;
    @Mock LargePayloadType payload2;
    @Mock LargePayloadType bodyLoad;

    @Test
    void validateSubmitRequestWithPayloadsAndBodyLoad() {
        List<LargePayloadType> payloadList = new ArrayList<>();
        payloadList.add(payload1);
        payloadList.add(payload2);

        Mockito.when(submitRequest.getPayload()).thenReturn(payloadList);
        Mockito.when(payload1.getPayloadId()).thenReturn("cid:message1");
        Mockito.when(payload2.getPayloadId()).thenReturn("cid:message2");
        Mockito.when(submitRequest.getBodyload()).thenReturn(bodyLoad);
        Mockito.when(bodyLoad.getPayloadId()).thenReturn("null");

        Assertions.assertThrows(SubmitMessageFault.class, () -> webServicePlugin.validateSubmitRequest(submitRequest));
    }

    @Test
    void validateSubmitRequestWithMissingPayloadIdForPayload() {
        List<LargePayloadType> payloadList = new ArrayList<>();
        payloadList.add(payload1);

        Mockito.when(submitRequest.getPayload()).thenReturn(payloadList);
        Mockito.when(payload1.getPayloadId()).thenReturn(null);

        Assertions.assertThrows(SubmitMessageFault.class, () -> webServicePlugin.validateSubmitRequest(submitRequest));
    }

    @Test
    void validateSubmitRequestWithPayloadIdAddedForBodyLoad() throws SubmitMessageFault {
        Mockito.when(submitRequest.getBodyload()).thenReturn(bodyLoad);
        Mockito.when(bodyLoad.getPayloadId()).thenReturn("cid:message");

        Assertions.assertThrows(SubmitMessageFault.class, () -> webServicePlugin.validateSubmitRequest(submitRequest));
    }

    @Mock RetrieveMessageResponse retrieveMessageResponse;
    @Mock Messaging ebMSHeaderInfo;

    @Test
    public void test_SubmitMessage_MessageIdHavingEmptySpaces() throws SubmitMessageFault {
        eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.UserMessage userMessage = Mockito.mock(eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.UserMessage.class);
        eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.MessageInfo messageInfo = Mockito.mock(eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.MessageInfo.class);
        Mockito.when(ebMSHeaderInfo.getUserMessage()).thenReturn(userMessage);
        Mockito.when(userMessage.getMessageInfo()).thenReturn(messageInfo);
        Mockito.when(messageInfo.getMessageId()).thenReturn("-Dom137-- ");
        Mockito.when(wsPlugin.submitMessage(Mockito.any())).thenReturn(messageSubmitResult);

        webServicePlugin.submitMessage(submitRequest, ebMSHeaderInfo);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(messageExtService).cleanMessageIdentifier(captor.capture());
        assertEquals("-Dom137-- ", captor.getValue(), "The message identifier should have been cleaned before retrieving the message");
    }

    @Mock RetrieveMessageRequest retrieveMessageRequest;

    @Test
    public void cleansTheMessageIdentifierBeforeRetrievingTheMessageByItsIdentifier() {
        ObjectFactory objectFactory = new ObjectFactory();
        Mockito.when(retrieveMessageRequest.getMessageID()).thenReturn(objectFactory.createRetrieveMessageRequestMessageID("-Dom137--"));

        // retrieval fails because the message is not in the log, but only after the identifier has been cleaned
        Assertions.assertThrows(RetrieveMessageFault.class, () -> webServicePlugin.retrieveMessage(
                retrieveMessageRequest, new Holder<>(retrieveMessageResponse), new Holder<>(ebMSHeaderInfo)));

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(messageExtService).cleanMessageIdentifier(captor.capture());
        assertEquals("-Dom137--", captor.getValue(), "The message identifier should have been cleaned before retrieving the message");
    }

    @Mock StatusRequestWithAccessPointRole statusRequest;
    @Mock MessageRetriever messageRetriever;

    @Test
    public void cleansTheMessageIdentifierBeforeRetrievingTheStatusOfAMessageByItsIdentifier() throws StatusFault, MessageNotFoundException {
        Mockito.when(messageExtService.cleanMessageIdentifier(MESSAGE_ID)).thenReturn(MESSAGE_ID);
        Mockito.when(statusRequest.getMessageID()).thenReturn(MESSAGE_ID);
        Mockito.when(statusRequest.getAccessPointRole()).thenReturn(MshRole.RECEIVING);
        Mockito.when(wsPlugin.getMessageRetriever()).thenReturn(messageRetriever);
        Mockito.when(messageRetriever.getStatus(MESSAGE_ID, MSHRole.RECEIVING)).thenReturn(MessageStatus.ACKNOWLEDGED);
        Mockito.when(messageExtService.isTrimmedStringLengthLongerThanDefaultMaxLength(MESSAGE_ID)).thenReturn(false);

        webServicePlugin.getStatusWithAccessPointRole(statusRequest);

        Mockito.verify(messageExtService).cleanMessageIdentifier(MESSAGE_ID);
        Mockito.verify(statusRequest).getMessageID();
        Mockito.verify(statusRequest, Mockito.times(2)).getAccessPointRole();
        Mockito.verify(wsPlugin).getMessageRetriever();
        Mockito.verify(messageRetriever).getStatus(MESSAGE_ID, MSHRole.RECEIVING);
        Mockito.verify(messageExtService).isTrimmedStringLengthLongerThanDefaultMaxLength(MESSAGE_ID);
    }

    @Test
    public void validateAccessPointRole() {
        Mockito.when(statusRequest.getAccessPointRole()).thenReturn(null);
        try {
            webServicePlugin.validateAccessPointRole(statusRequest.getAccessPointRole());
            Assertions.fail();
        } catch (StatusFault statusFault) {
            assertEquals("Access point role is invalid", statusFault.getMessage());
        }
    }


    @Test
    public void validateMessageId() {
        Mockito.when(statusRequest.getMessageID()).thenReturn("");
        try {
            webServicePlugin.validateMessageIdForGetStatus(statusRequest.getMessageID());
            Assertions.fail();
        } catch (StatusFault statusFault) {
            assertEquals(statusFault.getMessage(), "Message ID is empty");
        }
    }

    @Mock DomainDTO domainDTO;
    @Mock ListPushFailedMessagesRequest listPushFailedMessagesRequest;

    @Test
    public void listPushFailedMessagesEmptyMessageId() {
        Mockito.when(domainContextExtService.getCurrentDomainSafely()).thenReturn(domainDTO);
        Mockito.when(listPushFailedMessagesRequest.getMessageId()).thenReturn("");
        try {
            webServicePlugin.listPushFailedMessages(listPushFailedMessagesRequest);
            Assertions.fail();
        } catch (ListPushFailedMessagesFault listPushFailedMessagesFault) {
            assertEquals(listPushFailedMessagesFault.getMessage(), "Message ID is empty");
        }
    }

    @Mock RePushFailedMessagesRequest rePushFailedMessagesRequest;

    @Test
    public void rePushFailedMessages() {
        String messageId = org.apache.commons.lang3.StringUtils.repeat("X", 256);
        List<String> messageIds = new ArrayList<>();
        messageIds.add(messageId);
        Mockito.when(domainContextExtService.getCurrentDomainSafely()).thenReturn(domainDTO);
        Mockito.when(wsPluginPropertyManager.getKnownIntegerPropertyValue(PROP_LIST_REPUSH_MESSAGES_MAXCOUNT)).thenReturn(2);
        Mockito.when(messageExtService.cleanMessageIdentifier(messageId)).thenReturn(messageId);
        Mockito.when(rePushFailedMessagesRequest.getMessageID()).thenReturn(messageIds);
        try {
            webServicePlugin.rePushFailedMessages(rePushFailedMessagesRequest);
            Assertions.fail();
        } catch (RePushFailedMessagesFault rePushFailedMessagesFault) {
            assertEquals(rePushFailedMessagesFault.getMessage(), "Invalid Message Id. ");
        }
    }

}
