package eu.domibus.plugin.ws.backend.dispatch;

import eu.domibus.ext.services.XMLUtilExtService;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogEntity;
import eu.domibus.plugin.ws.backend.WSBackendMessageType;
import eu.domibus.plugin.ws.connector.WSPluginImpl;
import eu.domibus.plugin.ws.exception.WSPluginException;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.MessageInfo;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.Property;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.UserMessage;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.PayloadInfo;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.PartProperties;
import eu.domibus.plugin.ws.webservice.ExtendedPartInfo;
import eu.domibus.webservice.backend.generated.*;
import jakarta.xml.bind.Marshaller;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import jakarta.activation.DataHandler;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.soap.SOAPBody;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static eu.domibus.plugin.ws.backend.dispatch.WSPluginMessageBuilder.PAYLOAD_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * @author François Gautier
 * @since 5.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class WSPluginMessageBuilderTest {

    public static final String MESSAGE_ID = "messageId";
    public static final long MESSAGE_ENTITY_ID = 555;
    public static final long ENTITY_ID = 123;
    public static final String ORIGINAL_SENDER = "sender";
    public static final String FINAL_RECIPIENT = "recipient";
    public static final String HREF = "HREF";
    public static final String VALUE_FOUND = "VALUE_FOUND";
    public static final String MIME_TYPE = "MIME_TYPE";
    @InjectMocks
    private WSPluginMessageBuilder wsPluginMessageBuilder;

    @Mock
    private XMLUtilExtService xmlUtilExtService;

    @Mock
    private JAXBContext jaxbContextWebserviceBackend;

    @Mock
    private WSPluginImpl wsPlugin;

    @Mock
    private UserMessageMapper userMessageMapper;

    @Mock
    private ExtendedPartInfo partInfo;

    @Mock WSBackendMessageLogEntity messageLogEntity;

    @Test
    public void getJaxbElement_MessageStatusChange() {
        Mockito.when(messageLogEntity.getType()).thenReturn(WSBackendMessageType.MESSAGE_STATUS_CHANGE);
        Mockito.doReturn(new MessageStatusChange()).when(wsPluginMessageBuilder).getChangeStatus(messageLogEntity);

        Object jaxbElement = wsPluginMessageBuilder.getBody(messageLogEntity);
        assertEquals(MessageStatusChange.class, jaxbElement.getClass());
    }

    @Test
    public void getJaxbElement_sendSuccess() {
        Mockito.when(messageLogEntity.getType()).thenReturn(WSBackendMessageType.SEND_SUCCESS);
        Mockito.doReturn(new SendSuccess()).when(wsPluginMessageBuilder).getSendSuccess(messageLogEntity);

        Object jaxbElement = wsPluginMessageBuilder.getBody(messageLogEntity);
        assertEquals(SendSuccess.class, jaxbElement.getClass());
    }

    @Test
    public void getJaxbElement_deleteBatch() {
        Mockito.when(messageLogEntity.getType()).thenReturn(WSBackendMessageType.DELETED_BATCH);
        Mockito.doReturn(new DeleteBatch()).when(wsPluginMessageBuilder).getDeleteBatch(messageLogEntity);

        Object jaxbElement = wsPluginMessageBuilder.getBody(messageLogEntity);
        assertEquals(DeleteBatch.class, jaxbElement.getClass());
    }

    @Test
    public void getJaxbElement_delete() {
        Mockito.when(messageLogEntity.getType()).thenReturn(WSBackendMessageType.DELETED);
        Mockito.doReturn(new Delete()).when(wsPluginMessageBuilder).getDelete(messageLogEntity);

        Object jaxbElement = wsPluginMessageBuilder.getBody(messageLogEntity);
        assertEquals(Delete.class, jaxbElement.getClass());
    }

    @Test
    public void getJaxbElement_receiveSuccess() {
        Mockito.when(messageLogEntity.getType()).thenReturn(WSBackendMessageType.RECEIVE_SUCCESS);
        Mockito.doReturn(new ReceiveSuccess()).when(wsPluginMessageBuilder).getReceiveSuccess(messageLogEntity);

        Object jaxbElement = wsPluginMessageBuilder.getBody(messageLogEntity);
        assertEquals(ReceiveSuccess.class, jaxbElement.getClass());
    }

    @Test
    public void getJaxbElement_receiveFail() {
        Mockito.when(messageLogEntity.getType()).thenReturn(WSBackendMessageType.RECEIVE_FAIL);
        Mockito.doReturn(new ReceiveFailure()).when(wsPluginMessageBuilder).getReceiveFailure(messageLogEntity);

        Object jaxbElement = wsPluginMessageBuilder.getBody(messageLogEntity);
        assertEquals(ReceiveFailure.class, jaxbElement.getClass());
    }

    @Test
    public void getJaxbElement_sendFailure() {
        Mockito.when(messageLogEntity.getType()).thenReturn(WSBackendMessageType.SEND_FAILURE);
        Mockito.doReturn(new SendFailure()).when(wsPluginMessageBuilder).getSendFailure(messageLogEntity);

        Object jaxbElement = wsPluginMessageBuilder.getBody(messageLogEntity);
        assertEquals(SendFailure.class, jaxbElement.getClass());
    }

    @Test
    public void getSendSuccess() {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);
        SendSuccess sendSuccess = wsPluginMessageBuilder.getSendSuccess(messageLogEntity);
        assertEquals(MESSAGE_ID, sendSuccess.getMessageID());
    }

    @Test
    public void getSDelete() {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);
        Delete delete = wsPluginMessageBuilder.getDelete(messageLogEntity);
        assertEquals(MESSAGE_ID, delete.getMessageID());
    }

    @Test
    public void getDeleteBatch() {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);
        DeleteBatch sendSuccess = wsPluginMessageBuilder.getDeleteBatch(messageLogEntity);
        assertEquals(MESSAGE_ID, sendSuccess.getMessageIds().get(0));
    }

    @Test
    void getDeleteBatch_empty() {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn("");
        Assertions.assertThrows(WSPluginException.class, () -> wsPluginMessageBuilder.getDeleteBatch(messageLogEntity));
    }

    @Test
    public void getSendFailure() {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);
        SendFailure sendFailure = wsPluginMessageBuilder.getSendFailure(messageLogEntity);
        assertEquals(MESSAGE_ID, sendFailure.getMessageID());
    }

    @Test
    void getSubmitMessage_MessageNotFoundException() throws MessageNotFoundException {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);
        Mockito.when(messageLogEntity.getMessageEntityId()).thenReturn(MESSAGE_ENTITY_ID);
        Mockito.when(wsPlugin.browseMessage(Mockito.eq(MESSAGE_ENTITY_ID), Mockito.any(UserMessage.class))).thenThrow(new MessageNotFoundException());

        Assertions.assertThrows(WSPluginException.class, () -> wsPluginMessageBuilder.buildSOAPMessageSubmit(messageLogEntity));
    }

    @Test
    public void getReceiveFailure() {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);
        ReceiveFailure sendFailure = wsPluginMessageBuilder.getReceiveFailure(messageLogEntity);
        assertEquals(MESSAGE_ID, sendFailure.getMessageID());
    }

    @Test
    public void getReceiveSuccess() {
        Mockito.when(messageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);
        ReceiveSuccess sendFailure = wsPluginMessageBuilder.getReceiveSuccess(messageLogEntity);
        assertEquals(MESSAGE_ID, sendFailure.getMessageID());
    }

    @Mock SubmitRequest submitMessage;
    @Mock UserMessage userMessage;

    @Test
    public void fillInfoPartsForLargeFiles_noPayloadInfo() {
        Mockito.when(userMessage.getPayloadInfo()).thenReturn(null);
        Mockito.when(userMessage.getMessageInfo()).thenReturn(null);
        wsPluginMessageBuilder.fillInfoPartsForLargeFiles(submitMessage, userMessage);
    }

    @Test
    public void fillInfoPartsForLargeFiles_noPartInfo_empty() {
        PayloadInfo payloadInfo = Mockito.mock(PayloadInfo.class);
        Mockito.when(userMessage.getPayloadInfo()).thenReturn(payloadInfo);
        Mockito.when(payloadInfo.getPartInfo()).thenReturn(new ArrayList<>());
        Mockito.when(userMessage.getMessageInfo()).thenReturn(null);
        wsPluginMessageBuilder.fillInfoPartsForLargeFiles(submitMessage, userMessage);
    }

    @Test
    public void fillInfoPartsForLargeFiles_noPartInfo_empty2() {
        PayloadInfo payloadInfo = Mockito.mock(PayloadInfo.class);
        Mockito.when(userMessage.getPayloadInfo()).thenReturn(payloadInfo);
        Mockito.when(payloadInfo.getPartInfo()).thenReturn(new ArrayList<>());
        Mockito.when(userMessage.getMessageInfo()).thenReturn(new MessageInfo());
        wsPluginMessageBuilder.fillInfoPartsForLargeFiles(submitMessage, userMessage);
    }

    @Test
    public void fillInfoPartsForLargeFiles_noPartInfo_null() {
        PayloadInfo payloadInfo = Mockito.mock(PayloadInfo.class);
        Mockito.when(userMessage.getPayloadInfo()).thenReturn(payloadInfo);
        Mockito.when(payloadInfo.getPartInfo()).thenReturn(null);
        Mockito.when(userMessage.getMessageInfo()).thenReturn(null);
        wsPluginMessageBuilder.fillInfoPartsForLargeFiles(submitMessage, userMessage);
    }

    @Mock ExtendedPartInfo partInfo1;
    @Mock ExtendedPartInfo partInfo2;

    @Test
    public void fillInfoPartsForLargeFiles() {
        PayloadInfo payloadInfo = Mockito.mock(PayloadInfo.class);
        Mockito.when(userMessage.getPayloadInfo()).thenReturn(payloadInfo);
        Mockito.when(payloadInfo.getPartInfo()).thenReturn(Arrays.asList(partInfo1, partInfo2));
        WSPluginMessageBuilder spy = Mockito.spy(wsPluginMessageBuilder);
        Mockito.doNothing().when(spy).fillInfoPart(submitMessage, partInfo1);
        Mockito.doNothing().when(spy).fillInfoPart(submitMessage, partInfo2);
        spy.fillInfoPartsForLargeFiles(submitMessage, userMessage);
        Mockito.verify(spy).fillInfoPart(submitMessage, partInfo1);
        Mockito.verify(spy).fillInfoPart(submitMessage, partInfo2);
    }

    @Test
    public void fillInPart_inBody() {
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(null);
        Mockito.doReturn(WSPluginMessageBuilder.MIME_TYPE).when(wsPluginMessageBuilder).getAnyPropertyValue(partInfo, WSPluginMessageBuilder.MIME_TYPE);
        Mockito.doReturn(PAYLOAD_NAME).when(wsPluginMessageBuilder).getAnyPropertyValue(partInfo, PAYLOAD_NAME);
        Mockito.when(partInfo.isInBody()).thenReturn(true);

        LargePayloadType[] captured = new LargePayloadType[1];
        Mockito.doAnswer(invocation -> {
            captured[0] = invocation.getArgument(0);
            return null;
        }).when(submitMessage).setBodyload(Mockito.any(LargePayloadType.class));

        wsPluginMessageBuilder.fillInfoPart(submitMessage, partInfo);

        assertEquals(WSPluginMessageBuilder.MIME_TYPE, captured[0].getMimeType());
        assertEquals(PAYLOAD_NAME, captured[0].getPayloadName());
        assertNull(captured[0].getPayloadId());
    }

    @Mock DataHandler dataHandler;

    @Test
    public void fillInPart_notInBody() {
        List<LargePayloadType> largePayloadTypes = new ArrayList<>();
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(dataHandler.getContentType()).thenReturn("contentType");
        Mockito.doReturn(WSPluginMessageBuilder.MIME_TYPE).when(wsPluginMessageBuilder).getAnyPropertyValue(partInfo, WSPluginMessageBuilder.MIME_TYPE);
        Mockito.doReturn(PAYLOAD_NAME).when(wsPluginMessageBuilder).getAnyPropertyValue(partInfo, PAYLOAD_NAME);
        Mockito.when(partInfo.isInBody()).thenReturn(false);
        Mockito.when(submitMessage.getPayload()).thenReturn(largePayloadTypes);
        Mockito.when(partInfo.getHref()).thenReturn(HREF);

        wsPluginMessageBuilder.fillInfoPart(submitMessage, partInfo);

        assertEquals(1, largePayloadTypes.size());
        assertEquals(dataHandler, largePayloadTypes.get(0).getValue());
        assertEquals(HREF, largePayloadTypes.get(0).getPayloadId());
        assertEquals(PAYLOAD_NAME, largePayloadTypes.get(0).getPayloadName());
    }

    @Mock ExtendedPartInfo extPartInfo;
    @Mock String mimeType;

    @Test
    public void getAnyPropertyValue_empty() {
        PartProperties partProperties = Mockito.mock(PartProperties.class);
        Mockito.when(extPartInfo.getPartProperties()).thenReturn(partProperties);
        Mockito.when(partProperties.getProperty()).thenReturn(new ArrayList<>());
        String anyPropertyValue = wsPluginMessageBuilder.getAnyPropertyValue(extPartInfo, mimeType);
        assertNull(anyPropertyValue);
    }

    @Mock Property property1;
    @Mock Property property2;

    @Test
    public void getAnyPropertyValue_ok() {
        PartProperties partProperties = Mockito.mock(PartProperties.class);
        Mockito.when(extPartInfo.getPartProperties()).thenReturn(partProperties);
        Mockito.when(partProperties.getProperty()).thenReturn(Arrays.asList(property1, property2));
        Mockito.when(property1.getName()).thenReturn("NOPE");
        Mockito.when(property2.getName()).thenReturn(MIME_TYPE);
        Mockito.when(property2.getValue()).thenReturn(VALUE_FOUND);
        String anyPropertyValue = wsPluginMessageBuilder.getAnyPropertyValue(extPartInfo, MIME_TYPE);
        assertEquals(VALUE_FOUND, anyPropertyValue);
    }

    @Mock SendSuccess jaxbElement;
    @Mock SOAPMessage soapMessage;

    @Test
    public void buildSOAPMessage() {
        Mockito.doReturn(jaxbElement).when(wsPluginMessageBuilder).getBody(messageLogEntity);
        Mockito.doReturn(soapMessage).when(wsPluginMessageBuilder).createSOAPMessage(jaxbElement, null);
        SOAPMessage result = wsPluginMessageBuilder.buildSOAPMessage(messageLogEntity);
        assertEquals(soapMessage, result);
    }

    @Mock SendSuccess sendSuccess;
    @Mock SOAPBody soapBody;

    @Test
    @Disabled("EDELIVERY-10727")
    public void createSOAPMessage() throws SOAPException, JAXBException {
        Mockito.when(xmlUtilExtService.getMessageFactorySoap12().createMessage()).thenReturn(soapMessage);
        Mockito.when(soapMessage.getSOAPBody()).thenReturn(soapBody);
        Marshaller marshaller = Mockito.mock(Marshaller.class);
        Mockito.when(jaxbContextWebserviceBackend.createMarshaller()).thenReturn(marshaller);

        wsPluginMessageBuilder.createSOAPMessage(sendSuccess, null);

        Mockito.verify(marshaller, Mockito.times(1)).marshal(sendSuccess, soapBody);
        Mockito.verify(soapMessage, Mockito.times(1)).saveChanges();
    }

    @Test
    @Disabled("EDELIVERY-10727")
    public void createSOAPMessage_exception() throws SOAPException {
        Mockito.when(xmlUtilExtService.getMessageFactorySoap12().createMessage()).thenReturn(soapMessage);
        Mockito.when(soapMessage.getSOAPBody()).thenThrow(new SOAPException());
        Assertions.assertThrows(WSPluginException.class, () -> wsPluginMessageBuilder.createSOAPMessage(sendSuccess, null));
    }

    @Mock eu.domibus.webservice.backend.generated.UserMessage userMessageBack;

    @Test
    public void createSOAPMessage_userMessage() {
        Mockito.when(userMessageMapper.userMessageDTOToUserMessage(userMessage)).thenReturn(userMessageBack);
        wsPluginMessageBuilder.createSOAPMessage(
                wsPluginMessageBuilder.getSubmitMessage(userMessage),
                wsPluginMessageBuilder.getMessaging(userMessage));
    }
}
