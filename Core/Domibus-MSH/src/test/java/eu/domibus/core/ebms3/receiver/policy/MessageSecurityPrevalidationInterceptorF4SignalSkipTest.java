package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.util.SoapUtil;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.w3c.dom.Document;

import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.InputStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests which messages {@link MessageSecurityPrevalidationInterceptor} runs the early checks on
 * ({@link SignaturePartsValidator} and {@link EncryptionPartsValidator}): user messages, not signals (finding F4).
 * <p>
 * Both inputs are envelopes from {@code dataset/as4/security-findings/}: a receipt ({@code F4-wrapped-receipt.xml},
 * an {@code eb:SignalMessage}), for which neither validator is invoked, and a user message
 * ({@code F4-push-user-message.xml}), for which the signature check runs.
 * <p>
 * The pre-validation is only an early check: after WSS4J, {@code VerifiedSecurityPartsValidator} validates the signed
 * parts of receipts and pull requests as well (see {@code VerifiedSecurityPartsValidatorF1F3Test}). An ebMS error is
 * the one signal that may be unsigned (see {@code VerifiedSecurityPartsValidatorUnsecuredErrorTest}).
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class MessageSecurityPrevalidationInterceptorF4SignalSkipTest {

    private static final String SIGNAL_RESOURCE = "dataset/as4/security-findings/F4-wrapped-receipt.xml";
    private static final String USER_MESSAGE_RESOURCE = "dataset/as4/security-findings/F4-push-user-message.xml";

    @Mock
    private SoapUtil soapUtil;

    @Mock
    private SignaturePartsValidator signaturePartsValidator;

    @Mock
    private EncryptionPartsValidator encryptionPartsValidator;

    @Test
    void signalMessageSkipsTheSignedAndEncryptedPartsPrevalidation() throws Exception {
        MessageSecurityPrevalidationInterceptor interceptor = newInterceptor();
        SoapMessage message = incomingResponse(loadSoapMessage(SIGNAL_RESOURCE));

        interceptor.handleMessage(message);

        verifyNoInteractions(signaturePartsValidator, encryptionPartsValidator);
    }

    @Test
    void control_userMessageIsPrevalidated() throws Exception {
        MessageSecurityPrevalidationInterceptor interceptor = newInterceptor();
        SoapMessage message = incomingResponse(loadSoapMessage(USER_MESSAGE_RESOURCE));
        when(soapUtil.attachmentExists(message)).thenReturn(false);

        interceptor.handleMessage(message);

        verify(signaturePartsValidator, times(1))
                .validateSignatureParts(eq(message), any(), any(SecurityProfileConfiguration.class), anyBoolean(), any());
    }

    private MessageSecurityPrevalidationInterceptor newInterceptor() {
        return new MessageSecurityPrevalidationInterceptor(soapUtil, signaturePartsValidator, encryptionPartsValidator);
    }

    /**
     * Wraps the SAAJ message in a CXF inbound SOAP response carrying a signature-enabled security profile, as the
     * interceptor expects on the response path.
     */
    private SoapMessage incomingResponse(SOAPMessage saajMessage) {
        SoapMessage message = new SoapMessage(new MessageImpl());
        message.put(Message.INBOUND_MESSAGE, Boolean.TRUE);
        message.put(Message.REQUESTOR_ROLE, Boolean.TRUE);
        ExchangeImpl exchange = new ExchangeImpl();
        exchange.put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, new SecurityProfileConfiguration().signatureEnabled(true));
        message.setExchange(exchange);
        message.setContent(SOAPMessage.class, saajMessage);
        return message;
    }

    private SOAPMessage loadSoapMessage(String resource) throws Exception {
        Document document;
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + resource);
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            document = builder.parse(inputStream);
        }
        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }
}
