package eu.domibus.core.ebms3.sender;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.ebms3.model.ObjectFactory;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusDateTimeException;
import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.SoapElementsExtractorUtilImpl;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDefaultService;
import eu.domibus.core.util.DomibusDateFormatter;
import eu.domibus.core.util.DomibusDomUtil;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPElement;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.namespace.QName;
import java.time.format.DateTimeFormatter;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.*;

/**
 * @author François Gautier
 * @since 4.2
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
public class ResponseHandlerTest {

    public static final String MESSAGE_ID = "MESSAGE_ID";
    public static final String DETAIL = "Problem occurred during marshalling";
    public static final DomibusDateTimeException CAUSE = new DomibusDateTimeException("TEST");
    @InjectMocks
    private ResponseHandler responseHandler;
    @Mock
    private SignalMessageLogDefaultService signalMessageLogDefaultService;
    @Mock
    private NonRepudiationService nonRepudiationService;
    @Mock
    private SignalMessageDao signalMessageDao;
    @Mock
    protected MessageUtil messageUtil;
    @Mock
    private ErrorLogService errorLogService;
    @Mock
    private UserMessageDao userMessageDao;
    @Mock
    private SOAPMessage soapMessage;
    @Mock
    private Ebms3Messaging ebms3Messaging;
    @Mock
    private Ebms3SignalMessage ebms3SignalMessage;
    @Mock
    private ResponseHandler.ResponseStatus responseStatus;
    @Mock
    Ebms3Converter ebms3Converter;
    @Mock
    MshRoleDao mshRoleDao;

    @Test
    public void verifyResponse_ok() throws EbMS3Exception, SOAPException {
        when(messageUtil.getMessagingWithDom(soapMessage)).thenReturn(ebms3Messaging);
        when(ebms3Messaging.getSignalMessage()).thenReturn(ebms3SignalMessage);
        // Spy to allow partial mocking of getResponseStatus
        ResponseHandler spyHandler = spy(responseHandler);
        doReturn(responseStatus).when(spyHandler).getResponseStatus(ebms3SignalMessage);

        ResponseResult responseResult = spyHandler.verifyResponse(soapMessage, null);

        Assertions.assertNotNull(responseResult);
        assertThat(responseResult.getResponseStatus(), is(responseStatus));

        verify(messageUtil).getMessagingWithDom(soapMessage);
        verify(ebms3Messaging).getSignalMessage();
        verify(spyHandler).getResponseStatus(ebms3SignalMessage);
    }

    @Test
    public void verifyResponse_exception() throws EbMS3Exception, SOAPException {
        when(messageUtil.getMessagingWithDom(soapMessage)).thenThrow(CAUSE);
        try {
            responseHandler.verifyResponse(soapMessage, MESSAGE_ID);
            Assertions.fail();
        } catch (EbMS3Exception e) {
            assertThat(e.getEbMS3ErrorCode(), is(ErrorCode.EbMS3ErrorCode.EBMS_0004));
            assertThat(e.getErrorDetail(), is(DETAIL));
            assertThat(e.getRefToMessageId(), is(MESSAGE_ID));
            assertThat(e.getMshRole(), is(MSHRole.SENDING));
            assertThat(e.getCause(), is(CAUSE));
        }
        verify(messageUtil).getMessagingWithDom(soapMessage);
    }

    @Test
    public void verifyResponse_nullResponse() {
        EbMS3Exception exception = assertResponseError(null, ErrorCode.EbMS3ErrorCode.EBMS_0004, DETAIL);

        SOAPException cause = Assertions.assertInstanceOf(SOAPException.class, exception.getCause());
        Assertions.assertEquals("SOAP message is missing", cause.getMessage());
    }

    @Test
    public void verifyResponse_missingSoapHeader() throws SOAPException {
        SOAPMessage response = newSoapResponse();
        response.getSOAPHeader().detachNode();

        EbMS3Exception exception = assertResponseError(response, ErrorCode.EbMS3ErrorCode.EBMS_0301, "Receipt is missing");

        UserMessageException cause = Assertions.assertInstanceOf(UserMessageException.class, exception.getCause());
        Assertions.assertEquals(DomibusCoreErrorCode.DOM_007, cause.getError());
    }

    @Test
    public void verifyResponse_missingMessaging() throws SOAPException {
        SOAPMessage response = newSoapResponse();

        EbMS3Exception exception = assertResponseError(response, ErrorCode.EbMS3ErrorCode.EBMS_0301, "Receipt is missing");

        UserMessageException cause = Assertions.assertInstanceOf(UserMessageException.class, exception.getCause());
        Assertions.assertEquals(DomibusCoreErrorCode.DOM_007, cause.getError());
    }

    @Test
    public void verifyResponse_validReceipt() throws SOAPException, EbMS3Exception {
        SOAPMessage response = newSoapResponse();
        SOAPElement messaging = response.getSOAPHeader().addHeaderElement(
                new QName(ObjectFactory._Messaging_QNAME.getNamespaceURI(), "Messaging", "eb"));
        SOAPElement signalMessage = messaging.addChildElement("SignalMessage", "eb");
        SOAPElement messageInfo = signalMessage.addChildElement("MessageInfo", "eb");
        messageInfo.addChildElement("Timestamp", "eb").addTextNode("2026-10-27T10:41:57Z");
        messageInfo.addChildElement("MessageId", "eb").addTextNode("receipt-id");
        messageInfo.addChildElement("RefToMessageId", "eb").addTextNode(MESSAGE_ID);
        signalMessage.addChildElement("Receipt", "eb");

        ResponseResult result = responseHandlerWithRealMessageUtil().verifyResponse(response, MESSAGE_ID);

        Assertions.assertEquals(ResponseHandler.ResponseStatus.OK, result.getResponseStatus());
        Ebms3SignalMessage parsedSignalMessage = result.getResponseMessaging().getSignalMessage();
        Assertions.assertNotNull(parsedSignalMessage.getReceipt());
        Assertions.assertEquals("receipt-id", parsedSignalMessage.getMessageInfo().getMessageId());
        Assertions.assertEquals(MESSAGE_ID, parsedSignalMessage.getMessageInfo().getRefToMessageId());
        Assertions.assertNotNull(parsedSignalMessage.getMessageInfo().getTimestamp());
    }

    private EbMS3Exception assertResponseError(SOAPMessage response, ErrorCode.EbMS3ErrorCode errorCode, String detail) {
        ResponseHandler handler = responseHandlerWithRealMessageUtil();
        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class,
                () -> handler.verifyResponse(response, MESSAGE_ID));
        Assertions.assertEquals(errorCode, exception.getEbMS3ErrorCode());
        Assertions.assertEquals(detail, exception.getErrorDetail());
        Assertions.assertEquals(MESSAGE_ID, exception.getRefToMessageId());
        Assertions.assertEquals(MSHRole.SENDING, exception.getMshRole());
        return exception;
    }

    private ResponseHandler responseHandlerWithRealMessageUtil() {
        MessageUtil realMessageUtil = new MessageUtil(mock(JAXBContext.class), mock(JAXBContext.class),
                new DomibusDateFormatter(DateTimeFormatter.ISO_DATE_TIME), mock(SoapUtil.class), mock(XMLUtil.class),
                mock(DomibusPropertyProvider.class), mock(SoapElementsExtractorUtilImpl.class), new DomibusDomUtil());
        return new ResponseHandler(signalMessageLogDefaultService, nonRepudiationService, signalMessageDao,
                realMessageUtil, errorLogService, ebms3Converter, userMessageDao, mshRoleDao);
    }

    private SOAPMessage newSoapResponse() throws SOAPException {
        return MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
    }
}
