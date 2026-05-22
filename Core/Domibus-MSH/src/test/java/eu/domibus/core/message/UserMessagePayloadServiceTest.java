package eu.domibus.core.message;

import com.sun.xml.messaging.saaj.soap.AttachmentPartImpl;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3PartInfo;
import eu.domibus.api.ebms3.model.Ebms3PartProperties;
import eu.domibus.api.ebms3.model.Ebms3Property;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.dictionary.PartPropertyDictionaryService;
import eu.domibus.core.payload.persistence.PayloadStorageExceptionMapper;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.w3c.dom.Node;

import jakarta.activation.DataHandler;
import jakarta.xml.soap.AttachmentPart;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.transform.TransformerException;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserMessagePayloadServiceTest {

    @Mock
    private SOAPMessage soapRequestMessage;
    @Mock
    private SoapUtil soapUtil;
    @Mock
    private XMLUtil xmlUtil;
    @Mock
    private PartInfoDao partInfoDao;
    @Mock
    private PartPropertyDictionaryService partPropertyDictionaryService;
    @Mock
    private PayloadStorageExceptionMapper payloadStorageExceptionMapper;

    @Test
    void test_HandlePayLoads_HappyFlowUsingEmptyCID() throws SOAPException, TransformerException, EbMS3Exception {
        UserMessagePayloadServiceImpl userMessagePayloadService = spy(createService());
        Ebms3Messaging ebms3Messaging = mock(Ebms3Messaging.class, Answers.RETURNS_DEEP_STUBS);
        Node bodyContent = mock(Node.class);
        DataHandler dataHandler = mock(DataHandler.class);

        Ebms3PartInfo ebms3PartInfo = new Ebms3PartInfo();
        ebms3PartInfo.setHref(null);

        when(ebms3Messaging.getUserMessage().getPayloadInfo().getPartInfo()).thenReturn(List.of(ebms3PartInfo));
        when(ebms3Messaging.getUserMessage().getMessageInfo().getMessageId()).thenReturn("messageId");
        when(soapRequestMessage.getAttachments()).thenReturn(Collections.emptyIterator());
        when(soapUtil.getChildElement(soapRequestMessage)).thenReturn(bodyContent);
        doReturn(dataHandler).when(userMessagePayloadService).getDataHandler(bodyContent);

        List<PartInfo> partInfos = userMessagePayloadService.handlePayloads(soapRequestMessage, ebms3Messaging, null);

        assertEquals(1, partInfos.size());
        assertTrue(partInfos.get(0).isInBody());
        assertSame(dataHandler, partInfos.get(0).getPayloadDatahandler());
    }

    @Test
    void test_HandlePayLoads_EmptyCIDAndBodyContent() throws SOAPException, TransformerException, EbMS3Exception {
        UserMessagePayloadServiceImpl userMessagePayloadService = createService();
        Ebms3Messaging ebms3Messaging = mock(Ebms3Messaging.class, Answers.RETURNS_DEEP_STUBS);

        when(ebms3Messaging.getUserMessage().getMessageInfo().getMessageId()).thenReturn("messageId");
        when(ebms3Messaging.getUserMessage().getPayloadInfo()).thenReturn(null);

        List<PartInfo> partInfos = userMessagePayloadService.handlePayloads(soapRequestMessage, ebms3Messaging, null);

        userMessagePayloadService.handlePayloads(soapRequestMessage, ebms3Messaging, null);

        assertTrue(partInfos.isEmpty());
        verifyNoInteractions(soapUtil);
    }

    @Test
    void test_HandlePayLoads_NullCIDMultiplePartInfo() throws SOAPException, TransformerException {
        UserMessagePayloadServiceImpl userMessagePayloadService = spy(createService());
        Ebms3Messaging ebms3Messaging = mock(Ebms3Messaging.class, Answers.RETURNS_DEEP_STUBS);
        Node bodyContent = mock(Node.class);
        DataHandler dataHandler = mock(DataHandler.class);
        Ebms3PartInfo part1 = UserMessageHandlerServiceImplTest.getPartInfo("MimeType", "text/xml", "");
        Ebms3PartInfo part2 = UserMessageHandlerServiceImplTest.getPartInfo("MimeType", "text/xml", "#1234");

        when(ebms3Messaging.getUserMessage().getMessageInfo().getMessageId()).thenReturn("messageId");
        when(ebms3Messaging.getUserMessage().getPayloadInfo().getPartInfo()).thenReturn(asList(part1, part2));
        when(partPropertyDictionaryService.findOrCreatePartProperty(anyString(), anyString(), any())).thenReturn(new PartProperty());
        when(soapRequestMessage.getAttachments()).thenReturn(Collections.emptyIterator());
        when(soapUtil.getChildElement(soapRequestMessage)).thenReturn(bodyContent);
        doReturn(dataHandler).when(userMessagePayloadService).getDataHandler(bodyContent);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> userMessagePayloadService.handlePayloads(soapRequestMessage, ebms3Messaging, null));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, exception.getEbMS3ErrorCode());
    }

    @Test
    void test_HandlePayLoads_HappyFlowUsingCID() throws SOAPException, TransformerException, EbMS3Exception {
        UserMessagePayloadServiceImpl userMessagePayloadService = createService();
        Ebms3Messaging ebms3Messaging = mock(Ebms3Messaging.class, Answers.RETURNS_DEEP_STUBS);
        DataHandler attachmentPartDataHandler = mock(DataHandler.class);
        Ebms3PartInfo partInfo = getEbms3PartInfo();
        AttachmentPartImpl attachmentPart1 = getAttachmentPart("AnotherContentID", null);
        AttachmentPartImpl attachmentPart2 = getAttachmentPart("message", attachmentPartDataHandler);
        Iterator<AttachmentPart> attachmentPartIterator = List.<AttachmentPart>of(attachmentPart1, attachmentPart2).iterator();

        when(ebms3Messaging.getUserMessage().getMessageInfo().getMessageId()).thenReturn("messageId");
        when(ebms3Messaging.getUserMessage().getPayloadInfo().getPartInfo()).thenReturn(List.of(partInfo));
        when(soapRequestMessage.getAttachments()).thenReturn(attachmentPartIterator);
        when(partPropertyDictionaryService.findOrCreatePartProperty(anyString(), anyString(), any())).thenReturn(new PartProperty());

        List<PartInfo> result = userMessagePayloadService.handlePayloads(soapRequestMessage, ebms3Messaging, null);

        assertEquals(1, result.size());
        assertFalse(result.get(0).isInBody());
        assertSame(attachmentPartDataHandler, result.get(0).getPayloadDatahandler());
    }

    @Test
    void test_HandlePayLoads_NoPayloadFound() throws TransformerException, SOAPException {
        UserMessagePayloadServiceImpl userMessagePayloadService = createService();
        Ebms3Messaging ebms3Messaging = mock(Ebms3Messaging.class, Answers.RETURNS_DEEP_STUBS);
        AttachmentPart attachmentPart1 = mock(AttachmentPart.class);
        AttachmentPart attachmentPart2 = mock(AttachmentPart.class);

        Ebms3PartInfo ebms3PartInfo = new Ebms3PartInfo();
        ebms3PartInfo.setHref("cid:message");

        when(ebms3Messaging.getUserMessage().getMessageInfo().getMessageId()).thenReturn("messageId");
        when(ebms3Messaging.getUserMessage().getPayloadInfo().getPartInfo()).thenReturn(List.of(ebms3PartInfo));
        when(soapRequestMessage.getAttachments()).thenReturn(List.of(attachmentPart1, attachmentPart2).iterator());
        when(attachmentPart1.getContentId()).thenReturn("AnotherContentID");
        when(attachmentPart2.getContentId()).thenReturn("message123");

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> userMessagePayloadService.handlePayloads(soapRequestMessage, ebms3Messaging, null));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0011, exception.getEbMS3ErrorCode());
        verify(attachmentPart1).setContentId(anyString());
        verify(attachmentPart2).setContentId(anyString());
    }

    @Test
    void persistUpdatedPayloads_throwsDomibusCoreException_whenMetadataUpdateAffectsNoRows() {
        UserMessagePayloadServiceImpl userMessagePayloadService = createService();
        PartInfo partInfo = mock(PartInfo.class);

        when(partInfo.getEntityId()).thenReturn(123L);
        when(partInfoDao.updatePayloadStorageFields(partInfo)).thenReturn(false);

        DomibusCoreException exception = assertThrows(DomibusCoreException.class,
                () -> userMessagePayloadService.persistUpdatedPayloads(List.of(partInfo)));

        assertEquals(DomibusCoreErrorCode.DOM_001, exception.getError());
        assertTrue(exception.getMessage().contains("Failed to persist payload storage metadata for partInfoEntityId [123]"));
        verify(partInfoDao).updatePayloadStorageFields(partInfo);
        verify(partInfoDao, never()).flush();
    }

    private UserMessagePayloadServiceImpl createService() {
        return new UserMessagePayloadServiceImpl(soapUtil, xmlUtil, partPropertyDictionaryService, partInfoDao, payloadStorageExceptionMapper);
    }

    private AttachmentPartImpl getAttachmentPart(String contentId, DataHandler dataHandler) {
        AttachmentPartImpl attachmentPart = new AttachmentPartImpl();
        attachmentPart.setContentId(contentId);
        if (dataHandler != null) {
            attachmentPart.setDataHandler(dataHandler);
        }
        return attachmentPart;
    }

    private Ebms3PartInfo getEbms3PartInfo() {
        Ebms3PartInfo partInfo = new Ebms3PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPartProperties(getEbms3PartProperties());
        return partInfo;
    }

    private Ebms3PartProperties getEbms3PartProperties() {
        Ebms3PartProperties partProperties = new Ebms3PartProperties();
        partProperties.getProperties().add(getEbms3Property());
        return partProperties;
    }

    private Ebms3Property getEbms3Property() {
        Ebms3Property property = new Ebms3Property();
        property.setName("MimeType");
        property.setValue("text/xml");
        return property;
    }
}
