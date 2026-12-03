package eu.domibus.core.message.reliability;

import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3Receipt;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.ebms3.model.Ebms3UserMessage;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.nonrepudiation.NonRepudiationCheckerImpl;
import eu.domibus.core.util.xml.XMLUtilImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.InputStream;
import java.io.StringWriter;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the reception awareness check of {@link ReliabilityChecker}, the one applied when non-repudiation is not
 * required: the receipt echoes the {@code eb:UserMessage} it acknowledges, and is accepted when that copy equals the
 * sent message and the receipt refers to it (finding F4).
 * <p>
 * This check is applied only where such a receipt is the expected one: {@code IncomingUserMessageReceiptHandler}
 * authorizes the sender of the receipt, which must be the party the message was sent to, and applies the check to a
 * Split-and-Join source message or to a leg that does not require non-repudiation (see
 * {@code IncomingUserMessageReceiptHandlerF4OffPathTest}). That the receipt must refer to the sent message is tested
 * here.
 * <p>
 * The sent message is loaded from {@code dataset/as4/security-findings/F4-push-user-message.xml}; the receipt's content
 * is its {@code eb:UserMessage}, echoed verbatim.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class ReliabilityCheckerF4ForgedReceiptUserMessageEqualityTest {

    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";

    private static final String SENT_MESSAGE_RESOURCE = "dataset/as4/security-findings/F4-push-user-message.xml";

    private static final String SENT_MESSAGE_ID = "held-message-id";

    private ReliabilityChecker reliabilityChecker;

    @BeforeEach
    void setUp() throws Exception {
        reliabilityChecker = new ReliabilityChecker();
        // protected fields, set directly (same package)
        reliabilityChecker.nonRepudiationChecker = new NonRepudiationCheckerImpl();
        reliabilityChecker.xmlUtil = new XMLUtilImpl(null);
        reliabilityChecker.jaxbContext = JAXBContext.newInstance(Ebms3UserMessage.class.getPackage().getName());
        // The push path (4-arg check) uses pushMatcher; a receipt matcher that expects a synchronous receipt.
        reliabilityChecker.pushMatcher = receiptMatcher();
    }

    @Test
    void receptionAwarenessReceiptEchoingTheSentUserMessageIsAccepted() throws Exception {
        Document sentMessage = loadSentMessage();
        SOAPMessage request = toSoapMessage(sentMessage);
        ResponseResult receipt = receiptEchoing(sentUserMessageXml(sentMessage), SENT_MESSAGE_ID);

        ReliabilityChecker.CheckResult result = reliabilityChecker.check(
                SENT_MESSAGE_ID, request, emptySoapMessage(), receipt, nonRepudiationDisabledReliability());

        assertEquals(ReliabilityChecker.CheckResult.OK, result,
                "A reception awareness receipt that refers to the sent message and echoes its eb:UserMessage is accepted");
    }

    /**
     * A receipt that echoes the sent user message but refers to another message is not a receipt for the sent message.
     */
    @Test
    void receiptEchoingTheSentUserMessageButReferringToAnotherMessageIsRejected() throws Exception {
        Document sentMessage = loadSentMessage();
        SOAPMessage request = toSoapMessage(sentMessage);
        ResponseResult receipt = receiptEchoing(sentUserMessageXml(sentMessage), "other-message-id");

        EbMS3Exception exception = assertThrows(EbMS3Exception.class, () ->
                reliabilityChecker.check(SENT_MESSAGE_ID, request, emptySoapMessage(), receipt, nonRepudiationDisabledReliability()));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0302, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("it refers to message [other-message-id] and not to the sent message [" + SENT_MESSAGE_ID + "]"),
                "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void control_receiptEchoingADifferentUserMessageIsRejected() throws Exception {
        Document sentMessage = loadSentMessage();
        SOAPMessage request = toSoapMessage(sentMessage);
        String differentUserMessage = sentUserMessageXml(sentMessage).replace("<eb:ConversationId>", "<eb:ConversationId>other-");
        assertNotEquals(sentUserMessageXml(sentMessage), differentUserMessage, "The echoed user message is expected to differ from the sent one");
        ResponseResult receiptForAnotherContent = receiptEchoing(differentUserMessage, SENT_MESSAGE_ID);

        ReliabilityChecker.CheckResult result = reliabilityChecker.check(
                SENT_MESSAGE_ID, request, emptySoapMessage(), receiptForAnotherContent, nonRepudiationDisabledReliability());

        assertNotEquals(ReliabilityChecker.CheckResult.OK, result,
                "Control: a receipt echoing a different eb:UserMessage does not match the sent message and is rejected");
    }

    // --- sent message / receipt ------------------------------------------------------------------------------------------

    private Document loadSentMessage() throws Exception {
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(SENT_MESSAGE_RESOURCE)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + SENT_MESSAGE_RESOURCE);
            }
            return newDocumentBuilder().parse(inputStream);
        }
    }

    /**
     * Serializes the sent message's {@code eb:UserMessage} element - this is what a reception awareness receipt echoes.
     */
    private String sentUserMessageXml(Document sentMessage) throws Exception {
        Element userMessage = (Element) sentMessage.getElementsByTagNameNS(EBMS_NS, "UserMessage").item(0);
        Transformer transformer = TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        StringWriter writer = new StringWriter();
        transformer.transform(new DOMSource(userMessage), new StreamResult(writer));
        return writer.toString();
    }

    /**
     * Builds a receipt whose {@code eb:Receipt} content is the given {@code eb:UserMessage} and which refers to the
     * given message.
     */
    private ResponseResult receiptEchoing(String userMessageContent, String refToMessageId) {
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId("receipt-signal-id");
        messageInfo.setRefToMessageId(refToMessageId);

        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        signalMessage.setMessageInfo(messageInfo);

        Ebms3Receipt receipt = new Ebms3Receipt();
        receipt.setAny(Collections.singletonList(userMessageContent));
        signalMessage.setReceipt(receipt);

        Ebms3Messaging responseMessaging = new Ebms3Messaging();
        responseMessaging.setSignalMessage(signalMessage);

        ResponseResult responseResult = new ResponseResult();
        responseResult.setResponseMessaging(responseMessaging);
        responseResult.setResponseStatus(ResponseHandler.ResponseStatus.OK);
        return responseResult;
    }

    private Reliability nonRepudiationDisabledReliability() {
        // Mirrors IncomingUserMessageReceiptHandler.getSourceMessageReliability().
        Reliability reliability = new Reliability();
        reliability.setNonRepudiation(false);
        reliability.setReplyPattern(ReplyPattern.RESPONSE);
        return reliability;
    }

    private ReliabilityMatcher receiptMatcher() {
        return new ReliabilityMatcher() {
            @Override
            public boolean matchReliableCallBack(Reliability reliability) {
                return false;
            }

            @Override
            public boolean matchReliableReceipt(Reliability reliability) {
                return true;
            }

            @Override
            public ReliabilityChecker.CheckResult fails() {
                return ReliabilityChecker.CheckResult.SEND_FAIL;
            }
        };
    }

    // --- helpers -----------------------------------------------------------------------------------------------------

    private SOAPMessage emptySoapMessage() throws Exception {
        return MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
    }

    private SOAPMessage toSoapMessage(Document document) throws Exception {
        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }

    private DocumentBuilder newDocumentBuilder() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder();
    }
}
