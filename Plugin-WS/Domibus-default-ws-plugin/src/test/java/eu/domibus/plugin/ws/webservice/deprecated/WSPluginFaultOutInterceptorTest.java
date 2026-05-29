package eu.domibus.plugin.ws.webservice.deprecated;

import eu.domibus.plugin.webService.generated.RetrieveMessageFault;
import eu.domibus.plugin.ws.webservice.WebServiceOperation;
import eu.domibus.test.common.SoapSampleUtil;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.service.model.BindingOperationInfo;
import org.apache.cxf.service.model.OperationInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.UnexpectedRollbackException;

import jakarta.persistence.OptimisticLockException;
import javax.xml.namespace.QName;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 4.1.4
 */
@SuppressWarnings({"ThrowableNotThrown", "ResultOfMethodCallIgnored"})
@ExtendWith(MockitoExtension.class)
@Deprecated
public class WSPluginFaultOutInterceptorTest {

    @InjectMocks
    private WSPluginFaultOutInterceptor wsPluginFaultOutInterceptor;

    @Mock
    private WebServicePluginExceptionFactory webServicePluginExceptionFactory;
    private final static String messageId = "43bb6883-77d2-4a41-bac4-52a485d50084@domibus.eu";

    private SoapFault soapFault;

    private SoapMessage message;


    @BeforeEach
    void beforeAll() throws Exception {
        soapFault = new SoapFault("Test", QName.valueOf("TEST"));
        message = new SoapSampleUtil().createSoapMessage("SOAPMessage2.xml", messageId);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void handleMessageWithNoException() {
        WSPluginFaultOutInterceptor spy = Mockito.spy(wsPluginFaultOutInterceptor);
        Mockito.doReturn(null).when(spy).getExceptionContent(message);

        spy.handleMessage(message);

        Mockito.verify(spy, Mockito.times(1)).getExceptionContent(message);
        Mockito.verifyNoMoreInteractions(spy);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void handleMessageWithException_forbiddenCode() {
        WSPluginFaultOutInterceptor spy = Mockito.spy(wsPluginFaultOutInterceptor);
        Mockito.doReturn(soapFault).when(spy).getExceptionContent(message);
        Mockito.doReturn(true).when(spy).soapFaultHasForbiddenCode(soapFault);
        Mockito.doReturn("Nope").when(spy).getMethodName(message);
        Mockito.doNothing().when(message).setContent(Mockito.eq(Exception.class), Mockito.any());
        Mockito.doReturn(null).when(soapFault).getCause();

        spy.handleMessage(message);

        Mockito.verify(spy, Mockito.times(1)).getExceptionContent(message);
        Mockito.verify(spy, Mockito.times(1)).soapFaultHasForbiddenCode(soapFault);
        Mockito.verify(spy, Mockito.times(1)).getMethodName(message);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void handleMessageWithException_UnknownMethod() {
        WSPluginFaultOutInterceptor spy = Mockito.spy(wsPluginFaultOutInterceptor);
        Mockito.doReturn(soapFault).when(spy).getExceptionContent(message);
        Mockito.doReturn(false).when(spy).soapFaultHasForbiddenCode(soapFault);
        Mockito.doReturn("Nope").when(spy).getMethodName(message);

        spy.handleMessage(message);

        Mockito.verify(spy, Mockito.times(1)).getExceptionContent(message);
        Mockito.verify(spy, Mockito.times(1)).soapFaultHasForbiddenCode(soapFault);
        Mockito.verify(spy, Mockito.times(1)).getMethodName(message);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void handleMessageWithException_RETRIEVE_MESSAGE() {
        WSPluginFaultOutInterceptor spy = Mockito.spy(wsPluginFaultOutInterceptor);
        Mockito.doReturn(soapFault).when(spy).getExceptionContent(message);
        Mockito.doReturn(false).when(spy).soapFaultHasForbiddenCode(soapFault);
        Mockito.doReturn(WebServiceOperation.RETRIEVE_MESSAGE).when(spy).getMethodName(message);
        Mockito.doNothing().when(spy).handleRetrieveMessage(message, soapFault);

        spy.handleMessage(message);

        Mockito.verify(spy, Mockito.times(1)).getExceptionContent(message);
        Mockito.verify(spy, Mockito.times(1)).soapFaultHasForbiddenCode(soapFault);
        Mockito.verify(spy, Mockito.times(1)).getMethodName(message);
        Mockito.verify(spy, Mockito.times(1)).handleRetrieveMessage(message, soapFault);
    }

    @Mock
    org.apache.cxf.common.i18n.Message cxfMessage;

    @Test
    public void soapFaultHasForbiddenCode() {
        ReflectionTestUtils.setField(soapFault, "message", cxfMessage);
        Mockito.when(cxfMessage.getCode()).thenReturn("TEST");
        boolean result = wsPluginFaultOutInterceptor.soapFaultHasForbiddenCode(soapFault);
        Assertions.assertFalse(result);
    }

    @Test
    public void soapFaultHasForbiddenCode_XML_STREAM_EXC() {
        ReflectionTestUtils.setField(soapFault, "message", cxfMessage);
        Mockito.when(cxfMessage.getCode()).thenReturn("XML_STREAM_EXC");
        boolean result = wsPluginFaultOutInterceptor.soapFaultHasForbiddenCode(soapFault);
        assertTrue(result);
    }

    @Test
    public void soapFaultHasForbiddenCode_XML_WRITE_EXC() {
        ReflectionTestUtils.setField(soapFault, "message", cxfMessage);
        Mockito.when(cxfMessage.getCode()).thenReturn("XML_WRITE_EXC");
        boolean result = wsPluginFaultOutInterceptor.soapFaultHasForbiddenCode(soapFault);
        assertTrue(result);
    }

    @Test
    public void handleRetrieveMessage() {
        UnexpectedRollbackException cause = new UnexpectedRollbackException("TEST");
        Exception exception = new Exception(cause);
        WSPluginFaultOutInterceptor spy = Mockito.spy(wsPluginFaultOutInterceptor);
        Mockito.doNothing().when(spy).handleRetrieveMessageUnexpectedRollbackException(message, exception, cause);

        spy.handleRetrieveMessage(message, exception);

        Mockito.verify(spy, Mockito.times(1)).handleRetrieveMessageUnexpectedRollbackException(message, exception, cause);
    }

    @Test
    public void handleRetrieveMessageUnexpectedRollbackException() {
        Exception exception = new Exception("Exception Message");
        UnexpectedRollbackException cause = new UnexpectedRollbackException("TEST");
        String errorMessage = "customMessage";
        WSPluginFaultOutInterceptor spy = Mockito.spy(wsPluginFaultOutInterceptor);
        Mockito.doReturn(errorMessage).when(spy).getRetrieveMessageErrorMessage(Mockito.any(UnexpectedRollbackException.class), Mockito.anyString());
        Mockito.when(webServicePluginExceptionFactory.createFault(Mockito.anyString())).thenReturn(WebServicePluginImpl.WEBSERVICE_OF.createFaultDetail());

        spy.handleRetrieveMessageUnexpectedRollbackException(message, exception, cause);

        assertInstanceOf(RetrieveMessageFault.class, message.getContent(Exception.class).getCause());
    }

    @Test
    public void getRetrieveMessageErrorMessage() {
        String messageId = "123";
        UnexpectedRollbackException unexpectedRollbackException = new UnexpectedRollbackException("TEST", new OptimisticLockException());

        String retrieveMessageErrorMessage = wsPluginFaultOutInterceptor.getRetrieveMessageErrorMessage(unexpectedRollbackException, messageId);
        assertTrue(retrieveMessageErrorMessage.contains("An attempt was made to download message"));
    }

    @Mock
    BindingOperationInfo bindingOperationInfo;
    @Mock
    OperationInfo operationInfo;

    @Test
    public void getMethodName() {
        String methodName = "myMethodName";

        ExchangeImpl e = new ExchangeImpl();
        message.setExchange(e);
        ReflectionTestUtils.setField(e, "bindingOp", bindingOperationInfo);
        Mockito.when(bindingOperationInfo.getOperationInfo()).thenReturn(operationInfo);
        Mockito.when(operationInfo.getInputName()).thenReturn(methodName);

        String result = wsPluginFaultOutInterceptor.getMethodName(message);
        Assertions.assertEquals(methodName, result);
    }

    @Test
    public void getMethodName_exchangeNull() {
        message.setExchange(null);

        String result = wsPluginFaultOutInterceptor.getMethodName(message);
        Assertions.assertNull(result);
    }

    @Test
    public void getMethodName_bindingOperationInfoNull() {
        String result = wsPluginFaultOutInterceptor.getMethodName(message);
        Assertions.assertNull(result);
    }

    @Test
    public void getMethodName_operationInfoNull() {
        ExchangeImpl e = new ExchangeImpl();
        message.setExchange(e);
        ReflectionTestUtils.setField(e, "bindingOp", bindingOperationInfo);
        Mockito.when(bindingOperationInfo.getOperationInfo()).thenReturn(null);

        String result = wsPluginFaultOutInterceptor.getMethodName(message);
        Assertions.assertNull(result);
    }

    @Test
    public void getExceptionContent() {
        Exception exception = new Exception();

        message.setContent(Exception.class, exception);

        Exception exceptionContent = wsPluginFaultOutInterceptor.getExceptionContent(message);

        assertEquals(exception, exceptionContent);
    }
}
