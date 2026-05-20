package eu.domibus.core.message.nonrepudiation;

import eu.domibus.api.model.MessageType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.interceptor.SoapInterceptorTest;
import eu.domibus.core.message.UserMessageContextKeyProvider;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.cxf.binding.soap.SoapMessage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.w3c.dom.Document;

import javax.xml.parsers.ParserConfigurationException;
import jakarta.xml.soap.SOAPException;
import javax.xml.stream.XMLStreamException;

import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class SaveRawEnvelopeInterceptorTest extends SoapInterceptorTest {

    @InjectMocks
    SaveRawEnvelopeInterceptor saveRawEnvelopeInterceptor;

    @Mock
    NonRepudiationService nonRepudiationService;

    @Mock
    protected UserMessageContextKeyProvider userMessageContextKeyProvider;

    @Test
    public void testHandleUserMessage(@Mock SpringContextProvider springContextProvider) throws XMLStreamException, ParserConfigurationException, SOAPException {
        Document doc = readDocument("dataset/as4/SoapRequestBinaryToken.xml");
        SoapMessage soapMessage = getSoapMessageForDom(doc);
        soapMessage.getExchange().put(UserMessage.MESSAGE_ID_CONTEXT_PROPERTY, "messageId");
        soapMessage.getExchange().put(UserMessage.USER_MESSAGE_ID_KEY_CONTEXT_PROPERTY, "123");
        Assertions.assertEquals(soapMessage.get(MSHDispatcher.MESSAGE_TYPE_OUT), MessageType.USER_MESSAGE);

        saveRawEnvelopeInterceptor.handleMessage(soapMessage);
        verify(nonRepudiationService).saveUserMessageRawEnvelope(anyString(), anyLong());
    }

    @Test
    public void testHandleSignalMessage() throws Exception {
        Long userMessageEntityId = 123L;
        String userMessageId = "456";

        SoapMessage message = new SoapSampleUtil().createSoapMessage("SOAPMessage2.xml", "id");

        message.getExchange().put(UserMessage.MESSAGE_ID_CONTEXT_PROPERTY, userMessageId);
        message.getExchange().put(UserMessage.USER_MESSAGE_ID_KEY_CONTEXT_PROPERTY, userMessageEntityId + "");
        message.getExchange().put(MSHDispatcher.MESSAGE_TYPE_OUT, MessageType.SIGNAL_MESSAGE);
        when(userMessageContextKeyProvider.getKeyFromTheCurrentMessage(UserMessage.USER_MESSAGE_DUPLICATE_KEY)).thenReturn("false");

        saveRawEnvelopeInterceptor.handleMessage(message);
        verify(nonRepudiationService).saveSignalMessageRawEnvelope(anyString(), eq(userMessageEntityId));
    }
}
