package eu.domibus.core.ebms3.sender;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.exceptions.DomibusDateTimeException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDefaultService;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.api.model.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;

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
    public void testSaveResponse() {
        UserMessage userMessage = new UserMessage();
        userMessage.setEntityId(1L);
        ServiceEntity serviceEntity = new ServiceEntity();
        serviceEntity.setValue("service");
        userMessage.setService(serviceEntity);
        ActionEntity actionEntity = new ActionEntity();
        actionEntity.setValue("action");
        userMessage.setAction(actionEntity);

        eu.domibus.api.ebms3.model.Ebms3Messaging ebms3MessagingResponse = new eu.domibus.api.ebms3.model.Ebms3Messaging();
        ebms3MessagingResponse.setSignalMessage(new eu.domibus.api.ebms3.model.Ebms3SignalMessage());

        SignalMessageResult signalMessageResult = mock(SignalMessageResult.class);
        SignalMessage signalMessage = new SignalMessage();
        signalMessage.setEntityId(2L);
        when(signalMessageResult.getSignalMessage()).thenReturn(signalMessage);
        when(ebms3Converter.convertFromEbms3(ebms3MessagingResponse)).thenReturn(signalMessageResult);
        when(userMessageDao.findByReference(1L)).thenReturn(userMessage);
        String rawXml = "rawXml";
        when(nonRepudiationService.extractRawXMLMessage(soapMessage)).thenReturn(rawXml);

        responseHandler.saveResponse(soapMessage, userMessage, ebms3MessagingResponse);

        verify(signalMessageDao).create(signalMessage);
        verify(nonRepudiationService).saveSignalMessageRawEnvelope(rawXml, 2L);
        verify(signalMessageLogDefaultService).save(eq(signalMessage), eq("service"), eq("action"));
    }

    @Test
    public void testSaveResponse_DataIntegrityViolation() {
        UserMessage userMessage = new UserMessage();
        userMessage.setEntityId(1L);
        ServiceEntity serviceEntity = new ServiceEntity();
        serviceEntity.setValue("service");
        userMessage.setService(serviceEntity);
        ActionEntity actionEntity = new ActionEntity();
        actionEntity.setValue("action");
        userMessage.setAction(actionEntity);

        eu.domibus.api.ebms3.model.Ebms3Messaging ebms3MessagingResponse = new eu.domibus.api.ebms3.model.Ebms3Messaging();
        ebms3MessagingResponse.setSignalMessage(new eu.domibus.api.ebms3.model.Ebms3SignalMessage());

        SignalMessageResult signalMessageResult = mock(SignalMessageResult.class);
        SignalMessage signalMessage = new SignalMessage();
        signalMessage.setEntityId(2L);
        when(signalMessageResult.getSignalMessage()).thenReturn(signalMessage);
        when(ebms3Converter.convertFromEbms3(ebms3MessagingResponse)).thenReturn(signalMessageResult);
        when(userMessageDao.findByReference(1L)).thenReturn(userMessage);
        String rawXml = "rawXml";
        when(nonRepudiationService.extractRawXMLMessage(soapMessage)).thenReturn(rawXml);

        doThrow(new DataIntegrityViolationException("test")).when(nonRepudiationService).saveSignalMessageRawEnvelope(rawXml, 2L);

        responseHandler.saveResponse(soapMessage, userMessage, ebms3MessagingResponse);

        verify(nonRepudiationService).updateSignalMessageRawEnvelope(rawXml, 2L);
    }
}
