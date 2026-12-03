package eu.domibus.core.message.reliability;

import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.util.DomibusDomUtil;
import eu.domibus.core.util.MessageUtil;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the two rules {@link ReliabilityChecker} applies to any receipt before comparing its content with the sent
 * message: the proof of the receipt is read only from inside the receipt of the ebMS header of the response, and the
 * receipt must refer to the message that was sent.
 *
 * @author Cosmin Baciu
 * @since 4.1
 */
public class ReliabilityCheckerTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String NRR_NS = "http://docs.oasis-open.org/ebxml-bp/ebbp-signals-2.0";

    private static final String MESSAGE_ID = "TestMessageId";
    private static final String SENT_MESSAGE_ID = "sent-message-id";

    private static final String NON_REPUDIATION_INFORMATION = "<ebbp:NonRepudiationInformation xmlns:ebbp=\"" + NRR_NS + "\"/>";

    private final ReliabilityChecker testInstance = new ReliabilityChecker();

    @BeforeEach
    void setUp() {
        // finding the ebMS header of the response uses no collaborator of MessageUtil
        testInstance.messageUtil = new MessageUtil(null, null, null, null, null, null, null, null);
        testInstance.domibusDomUtil = new DomibusDomUtil();
    }

    @Test
    public void getNonRepudiationDetailsNodeFromReceiptEmpty() throws Exception {
        SOAPMessage response = receipt("", "");

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> testInstance.getNonRepudiationDetailsNodeFromReceipt(response, MESSAGE_ID));
        assertThat(ebMS3Exception.getMessage(), containsString("Invalid NonRepudiationInformation: No element found"));
    }

    @Test
    public void getNonRepudiationDetailsNodeFromReceiptExists() throws Exception {
        SOAPMessage response = receipt("", NON_REPUDIATION_INFORMATION);

        Node result = testInstance.getNonRepudiationDetailsNodeFromReceipt(response, MESSAGE_ID);

        assertEquals("NonRepudiationInformation", result.getLocalName());
        assertEquals("Receipt", result.getParentNode().getLocalName());
    }

    /**
     * An element of the right name outside the receipt, here in a SOAP header of its own, is not the proof of the
     * receipt: it is not read, even when the receipt has none.
     */
    @Test
    public void getNonRepudiationDetailsNodeFromReceiptIgnoresAnElementOutsideTheReceipt() throws Exception {
        SOAPMessage response = receipt(NON_REPUDIATION_INFORMATION, "");

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> testInstance.getNonRepudiationDetailsNodeFromReceipt(response, MESSAGE_ID));
        assertThat(ebMS3Exception.getMessage(), containsString("Invalid NonRepudiationInformation: No element found"));
    }

    /**
     * The response is read from its first signal, so the proof is the one of the receipt of that signal: the proof of
     * another signal of the same header is not read.
     */
    @Test
    public void getNonRepudiationDetailsNodeFromReceiptIgnoresTheProofOfAnotherSignal() throws Exception {
        String firstSignalWithoutProof = "<eb:SignalMessage><eb:MessageInfo/><eb:Receipt><eb:UserMessage/></eb:Receipt></eb:SignalMessage>";
        String secondSignalWithProof = "<eb:SignalMessage><eb:MessageInfo/><eb:Receipt>" + NON_REPUDIATION_INFORMATION + "</eb:Receipt></eb:SignalMessage>";
        SOAPMessage response = toSoapMessage(envelope("<eb:Messaging>" + firstSignalWithoutProof + secondSignalWithProof + "</eb:Messaging>"));

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> testInstance.getNonRepudiationDetailsNodeFromReceipt(response, MESSAGE_ID));
        assertThat(ebMS3Exception.getMessage(), containsString("Invalid NonRepudiationInformation: No element found"));
    }

    @Test
    public void getNonRepudiationDetailsNodeFromReceiptWithTwoElements() throws Exception {
        SOAPMessage response = receipt("", NON_REPUDIATION_INFORMATION + NON_REPUDIATION_INFORMATION);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> testInstance.getNonRepudiationDetailsNodeFromReceipt(response, MESSAGE_ID));
        assertThat(ebMS3Exception.getMessage(), containsString("Invalid NonRepudiationInformation: More than one element found"));
    }

    @Test
    public void receiptReferringToTheSentMessageIsAccepted() {
        Assertions.assertDoesNotThrow(() -> testInstance.validateReceiptRefersToSentMessage(SENT_MESSAGE_ID, receiptSignalReferringTo(SENT_MESSAGE_ID), MESSAGE_ID));
    }

    @Test
    public void receiptReferringToAnotherMessageIsRejected() {
        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class,
                () -> testInstance.validateReceiptRefersToSentMessage(SENT_MESSAGE_ID, receiptSignalReferringTo("another-message-id"), MESSAGE_ID));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0302, ebMS3Exception.getEbMS3ErrorCode());
        assertThat(ebMS3Exception.getMessage(), containsString("it refers to message [another-message-id] and not to the sent message [" + SENT_MESSAGE_ID + "]"));
    }

    @Test
    public void receiptReferringToNoMessageIsRejected() {
        Assertions.assertThrows(EbMS3Exception.class,
                () -> testInstance.validateReceiptRefersToSentMessage(SENT_MESSAGE_ID, receiptSignalReferringTo(null), MESSAGE_ID));
    }

    /**
     * Without the id of the sent message, no receipt can be tied to it: a receipt that refers to no message is not
     * taken for a match.
     */
    @Test
    public void receiptIsRejectedWhenTheSentMessageHasNoId() {
        Assertions.assertThrows(EbMS3Exception.class,
                () -> testInstance.validateReceiptRefersToSentMessage(null, receiptSignalReferringTo(null), MESSAGE_ID));
        Assertions.assertThrows(EbMS3Exception.class,
                () -> testInstance.validateReceiptRefersToSentMessage(" ", receiptSignalReferringTo(" "), MESSAGE_ID));
    }

    private Ebms3SignalMessage receiptSignalReferringTo(String refToMessageId) {
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId(MESSAGE_ID);
        messageInfo.setRefToMessageId(refToMessageId);
        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        signalMessage.setMessageInfo(messageInfo);
        return signalMessage;
    }

    private SOAPMessage receipt(String otherHeaderBlocks, String receiptContent) throws Exception {
        return toSoapMessage(envelope(otherHeaderBlocks + "<eb:Messaging><eb:SignalMessage><eb:MessageInfo/><eb:Receipt>" + receiptContent + "</eb:Receipt></eb:SignalMessage></eb:Messaging>"));
    }

    private String envelope(String headerBlocks) {
        return "<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                + "<soap:Header>" + headerBlocks + "</soap:Header>"
                + "<soap:Body/>"
                + "</soap:Envelope>";
    }

    private SOAPMessage toSoapMessage(String envelope) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(envelope.getBytes(StandardCharsets.UTF_8)));

        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }
}
