package eu.domibus.core.message.nonrepudiation;

import eu.domibus.api.model.MessageType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.UserMessageContextKeyProvider;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.test.common.SpanRecorderExtension;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.MessageImpl;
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
 * Checks the OpenTelemetry spans created while the raw envelope of an outgoing message is saved for non-repudiation.
 */
@ExtendWith(MockitoExtension.class)
class SaveRawEnvelopeInterceptorSpanTest {

    @RegisterExtension
    final SpanRecorderExtension spanRecorder = new SpanRecorderExtension();

    @Mock
    NonRepudiationService nonRepudiationService;

    @Mock
    UserMessageContextKeyProvider userMessageContextKeyProvider;

    @Mock
    SoapUtil soapUtil;

    @Mock
    SOAPMessage receiptSoapMessage;

    @InjectMocks
    SaveRawEnvelopeInterceptor saveRawEnvelopeInterceptor;

    @Test
    void handleMessage_createsNonRepudiationSaveSpan_whenReceiptEnvelopeIsSaved() throws Exception {
        // given
        Exchange exchange = new ExchangeImpl();
        exchange.put(MSHDispatcher.MESSAGE_TYPE_OUT, MessageType.SIGNAL_MESSAGE);
        exchange.put(UserMessage.USER_MESSAGE_ID_KEY_CONTEXT_PROPERTY, "123");
        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setExchange(exchange);
        message.setContent(SOAPMessage.class, receiptSoapMessage);
        when(soapUtil.getRawXMLMessage(receiptSoapMessage)).thenReturn("<receipt/>");

        // when
        saveRawEnvelopeInterceptor.handleMessage(message);

        // then
        assertTrue(spanRecorder.getSpanNames().contains(SpanNames.NON_REPUDIATION_SAVE), "non-repudiation save span created");
        verify(nonRepudiationService).saveSignalMessageRawEnvelope("<receipt/>", 123L);
    }
}
