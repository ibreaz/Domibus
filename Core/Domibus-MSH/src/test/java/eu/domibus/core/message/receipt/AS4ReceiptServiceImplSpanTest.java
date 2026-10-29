package eu.domibus.core.message.receipt;

import eu.domibus.api.model.UserMessage;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.generator.id.MessageIdGenerator;
import eu.domibus.core.message.ReceiptDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.core.util.TimestampDateFormatter;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.test.common.SpanRecorderExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.Answers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.xml.soap.MessageFactory;
import javax.xml.soap.SOAPMessage;
import javax.xml.transform.Templates;
import javax.xml.transform.Transformer;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Checks the OpenTelemetry spans created while the AS4 receipt of a user message is generated.
 */
@ExtendWith(MockitoExtension.class)
class AS4ReceiptServiceImplSpanTest {

    @RegisterExtension
    final SpanRecorderExtension spanRecorder = new SpanRecorderExtension();

    @Mock
    TimestampDateFormatter timestampDateFormatter;

    @Mock
    MessageIdGenerator messageIdGenerator;

    @Mock
    UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Mock
    SignalMessageDao signalMessageDao;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    MessageUtil messageUtil;

    @Mock
    SoapUtil soapUtil;

    @Mock
    XMLUtil xmlUtil;

    @Mock
    Ebms3Converter ebms3Converter;

    @Mock
    MshRoleDao mshRoleDao;

    @Mock
    ReceiptDao receiptDao;

    @Mock
    MessageFactory messageFactory;

    @Mock
    Templates templates;

    @Mock
    Transformer transformer;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    SOAPMessage request;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    SOAPMessage receipt;

    @InjectMocks
    AS4ReceiptServiceImpl as4ReceiptService;

    @Test
    void generateReceipt_createsReceiptGenerateSpan_whenReceiptIsSentInTheResponse() throws Exception {
        // given
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("received-message-id");
        as4ReceiptService.templates = templates;
        when(xmlUtil.getMessageFactorySoap12()).thenReturn(messageFactory);
        when(messageFactory.createMessage()).thenReturn(receipt);
        when(templates.newTransformer()).thenReturn(transformer);

        // when
        SOAPMessage generatedReceipt = as4ReceiptService.generateReceipt(request, userMessage, ReplyPattern.RESPONSE, false, false, false);

        // then
        assertSame(receipt, generatedReceipt, "generated receipt returned");
        assertTrue(spanRecorder.getSpanNames().contains(SpanNames.RECEIPT_GENERATE), "receipt span created");
    }
}
