package eu.domibus.plugin.ws.webservice.deprecated;

import eu.domibus.common.MessageStatus;
import eu.domibus.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.MessageInfo;
import eu.domibus.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.Messaging;
import eu.domibus.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.UserMessage;
import eu.domibus.ext.services.*;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.messaging.DuplicateMessageException;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.plugin.webService.generated.*;
import eu.domibus.plugin.ws.connector.WSPluginImpl;
import eu.domibus.plugin.ws.property.WSPluginPropertyManager;
import eu.domibus.plugin.ws.webservice.WSPluginDateUtil;
import eu.domibus.plugin.ws.message.WSMessageLogDao;
import eu.domibus.plugin.ws.webservice.deprecated.mapper.WSPluginMessagingMapper;
import jakarta.xml.ws.Holder;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Cosmin Baciu
 * @since 4.0.2
 */
//TODO: uncomment when EDELIVERY-15352 is implemented
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@Deprecated
public class WebServicePluginImplTest {

    public static final String MESSAGE_ID = "messageId";

    @InjectMocks
    private WebServicePluginImpl webServicePlugin;

    @Mock
    private MessageAcknowledgeExtService messageAcknowledgeExtService;

    @Mock
    protected WebServicePluginExceptionFactory webServicePluginExceptionFactory;

    @Mock
    protected WSMessageLogDao wsMessageLogDao;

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
    private WSPluginMessagingMapper messagingMapper;
    @Mock
    private WSPluginDateUtil wsPluginDateUtil;


    @Mock SubmitRequest submitRequest;
    @Mock LargePayloadType payload1;
    @Mock LargePayloadType payload2;
    @Mock LargePayloadType bodyLoad;

    @BeforeEach
    public void injectAutowiredFields() {
        // Mockito instantiates WebServicePluginImpl through its constructor, so its @Autowired fields are not populated
        ReflectionTestUtils.setField(webServicePlugin, "wsPluginDateUtil", wsPluginDateUtil);
    }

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
    void validateSubmitRequestWithMissingPayloadIdForPayload() throws SubmitMessageFault {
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
        UserMessage userMessage = Mockito.mock(UserMessage.class);
        MessageInfo messageInfo = Mockito.mock(MessageInfo.class);
        Mockito.when(ebMSHeaderInfo.getUserMessage()).thenReturn(userMessage);
        Mockito.when(userMessage.getMessageInfo()).thenReturn(messageInfo);
        Mockito.when(messageInfo.getMessageId()).thenReturn("-Dom137-- ");
        Mockito.when(messageExtService.cleanMessageIdentifier("-Dom137-- ")).thenReturn("-Dom137--");
        // the header is mapped to the generated model before submission
        Mockito.when(messagingMapper.messagingToEntity(ebMSHeaderInfo)).thenReturn(
                new eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.Messaging());

        webServicePlugin.submitMessage(submitRequest, ebMSHeaderInfo);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(messageExtService).cleanMessageIdentifier(captor.capture());
        assertEquals("-Dom137-- ", captor.getValue(), "The message identifier should have been cleaned before retrieving the message");
    }

    @Mock RetrieveMessageRequest retrieveMessageRequest;

    @Test
    public void cleansTheMessageIdentifierBeforeRetrievingTheMessageByItsIdentifier() throws RetrieveMessageFault {
        Mockito.when(retrieveMessageRequest.getMessageID()).thenReturn("-Dom137--");
        Mockito.when(messageExtService.cleanMessageIdentifier("-Dom137--")).thenReturn("-Dom137--");

        // the lookup itself fails here; what matters is that the identifier was cleaned first
        Assertions.assertThrows(RetrieveMessageFault.class,
                () -> webServicePlugin.retrieveMessage(retrieveMessageRequest, new Holder<>(retrieveMessageResponse), new Holder<>(ebMSHeaderInfo)));

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(messageExtService).cleanMessageIdentifier(captor.capture());
        assertEquals("-Dom137--", captor.getValue(), "The message identifier should have been cleaned before retrieving the message");
    }

    @Mock StatusRequest statusRequest;
    @Mock MessageRetriever messageRetriever;

    @Test
    public void cleansTheMessageIdentifierBeforeRetrievingTheStatusOfAMessageByItsIdentifier() throws StatusFault, MessageNotFoundException, DuplicateMessageException {
        Mockito.when(statusRequest.getMessageID()).thenReturn(MESSAGE_ID);
        Mockito.when(messageExtService.cleanMessageIdentifier(MESSAGE_ID)).thenReturn(MESSAGE_ID);
        Mockito.when(wsPlugin.getMessageRetriever()).thenReturn(messageRetriever);
        Mockito.when(messageRetriever.getStatus(MESSAGE_ID)).thenReturn(MessageStatus.ACKNOWLEDGED);

        webServicePlugin.getStatus(statusRequest);

        Mockito.verify(statusRequest, Mockito.times(2)).getMessageID();
        Mockito.verify(messageExtService).cleanMessageIdentifier(MESSAGE_ID);
        Mockito.verify(wsPlugin).getMessageRetriever();
        Mockito.verify(messageRetriever).getStatus(MESSAGE_ID);
    }

}
