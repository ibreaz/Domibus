package eu.domibus.core.util;

import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests {@link MessageUtil#isUnsecuredErrorSignal} and {@link MessageUtil#containsOnlyErrorSignals}, which tell an ebMS
 * error that came without WS-Security from any other message.
 * <p>
 * An ebMS error does not have to be signed, so a response recognized as one is accepted without a signature. The
 * recognition is therefore strict: the ebMS header must carry error signals and nothing else. In particular an element
 * of another namespace named {@code Receipt}, {@code PullRequest} or {@code UserMessage} disqualifies the header,
 * because the header is later read by local name and such an element would be taken for the real one: an unsigned
 * "error" could otherwise carry a receipt.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class MessageUtilUnsecuredErrorSignalTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String WSSE_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";
    private static final String OTHER_NS = "urn:other";

    private static final String MESSAGE_INFO = "<eb:MessageInfo><eb:MessageId>signal-id</eb:MessageId></eb:MessageInfo>";
    private static final String ERROR = "<eb:Error errorCode=\"EBMS:0001\" severity=\"failure\"><eb:Description xml:lang=\"en\">error</eb:Description></eb:Error>";
    private static final String ERROR_SIGNAL = "<eb:SignalMessage>" + MESSAGE_INFO + ERROR + "</eb:SignalMessage>";
    private static final String RECEIPT_SIGNAL = "<eb:SignalMessage>" + MESSAGE_INFO + "<eb:Receipt/></eb:SignalMessage>";
    private static final String USER_MESSAGE = "<eb:UserMessage/>";
    private static final String SOAP_FAULT = "<soap:Fault><soap:Code><soap:Value>soap:Receiver</soap:Value></soap:Code>"
            + "<soap:Reason><soap:Text xml:lang=\"en\">error</soap:Text></soap:Reason></soap:Fault>";

    // the methods under test use no collaborator
    private final MessageUtil messageUtil = new MessageUtil(null, null, null, null, null, null, null, null);

    @ParameterizedTest(name = "{0}")
    @MethodSource("errorOnlyHeaders")
    void headerWithNothingButErrorSignalsIsAnErrorOnlyHeader(String description, String messagingContent) throws Exception {
        Element envelope = envelope("", messagingContent, "");

        assertTrue(messageUtil.containsOnlyErrorSignals(messagingOf(envelope)));
        assertTrue(messageUtil.isUnsecuredErrorSignal(envelope));
    }

    static Stream<Arguments> errorOnlyHeaders() {
        return Stream.of(
                Arguments.of("one error", ERROR_SIGNAL),
                Arguments.of("several errors in one signal", "<eb:SignalMessage>" + MESSAGE_INFO + ERROR + ERROR + "</eb:SignalMessage>"),
                Arguments.of("error without message info", "<eb:SignalMessage>" + ERROR + "</eb:SignalMessage>"),
                Arguments.of("several error signals", ERROR_SIGNAL + ERROR_SIGNAL),
                Arguments.of("error with comments and white space", "\n  <!-- c -->\n  <eb:SignalMessage>\n    " + MESSAGE_INFO + "\n    <!-- c -->" + ERROR + "\n  </eb:SignalMessage>\n")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("headersThatAreNotErrorOnly")
    void headerWithAnythingElseIsNotAnErrorOnlyHeader(String description, String messagingContent) throws Exception {
        Element envelope = envelope("", messagingContent, "");

        assertFalse(messageUtil.containsOnlyErrorSignals(messagingOf(envelope)));
        assertFalse(messageUtil.isUnsecuredErrorSignal(envelope));
    }

    static Stream<Arguments> headersThatAreNotErrorOnly() {
        return Stream.of(
                Arguments.of("user message", USER_MESSAGE),
                Arguments.of("receipt", RECEIPT_SIGNAL),
                Arguments.of("pull request", "<eb:SignalMessage>" + MESSAGE_INFO + "<eb:PullRequest/></eb:SignalMessage>"),
                Arguments.of("error and receipt in the same signal", "<eb:SignalMessage>" + MESSAGE_INFO + "<eb:Receipt/>" + ERROR + "</eb:SignalMessage>"),
                Arguments.of("error and pull request in the same signal", "<eb:SignalMessage>" + MESSAGE_INFO + ERROR + "<eb:PullRequest/></eb:SignalMessage>"),
                Arguments.of("error signal followed by a receipt signal", ERROR_SIGNAL + RECEIPT_SIGNAL),
                Arguments.of("receipt signal followed by an error signal", RECEIPT_SIGNAL + ERROR_SIGNAL),
                Arguments.of("error signal with a user message", ERROR_SIGNAL + USER_MESSAGE),
                Arguments.of("error nested in a receipt", "<eb:SignalMessage>" + MESSAGE_INFO + "<eb:Receipt>" + ERROR + "</eb:Receipt></eb:SignalMessage>"),
                Arguments.of("signal without an error", "<eb:SignalMessage>" + MESSAGE_INFO + "</eb:SignalMessage>"),
                Arguments.of("empty header", ""),
                // elements of another namespace that a reading by local name would take for the real ones
                Arguments.of("error with a receipt of another namespace", "<eb:SignalMessage>" + MESSAGE_INFO + ERROR + "<other:Receipt>" + USER_MESSAGE + "</other:Receipt></eb:SignalMessage>"),
                Arguments.of("error with a pull request of another namespace", "<eb:SignalMessage>" + MESSAGE_INFO + ERROR + "<other:PullRequest/></eb:SignalMessage>"),
                Arguments.of("error signal with a user message of another namespace", ERROR_SIGNAL + "<other:UserMessage/>"),
                Arguments.of("error signal with a signal of another namespace", ERROR_SIGNAL + "<other:SignalMessage><eb:Receipt/></other:SignalMessage>"),
                Arguments.of("error in a signal of another namespace", "<other:SignalMessage>" + ERROR + "</other:SignalMessage>"),
                Arguments.of("error of another namespace", "<eb:SignalMessage>" + MESSAGE_INFO + "<other:Error/></eb:SignalMessage>"),
                Arguments.of("error with an extension element", "<eb:SignalMessage>" + MESSAGE_INFO + ERROR + "<other:Extension/></eb:SignalMessage>")
        );
    }

    /**
     * The way Domibus reports an error on the back channel: the error signal in the header and a SOAP fault in the body.
     */
    @Test
    void errorSignalWithASoapFaultInTheBodyIsAnUnsecuredErrorSignal() throws Exception {
        Element envelope = envelope("", ERROR_SIGNAL, SOAP_FAULT);

        assertTrue(messageUtil.isUnsecuredErrorSignal(envelope));
    }

    /**
     * An error that comes with a security header is secured: the regular processing verifies it.
     */
    @Test
    void errorSignalWithASecurityHeaderIsNotUnsecured() throws Exception {
        Element envelope = envelope("<wsse:Security xmlns:wsse=\"" + WSSE_NS + "\"/>", ERROR_SIGNAL, "");

        assertTrue(messageUtil.containsOnlyErrorSignals(messagingOf(envelope)));
        assertFalse(messageUtil.isUnsecuredErrorSignal(envelope));
    }

    /**
     * WSS4J does not process a security header addressed to another SOAP role, so for this access point the error has
     * no security.
     */
    @Test
    void errorSignalWithASecurityHeaderForAnotherRoleIsUnsecured() throws Exception {
        Element envelope = envelope("<wsse:Security xmlns:wsse=\"" + WSSE_NS + "\" soap:role=\"urn:another-role\"/>", ERROR_SIGNAL, "");

        assertTrue(messageUtil.isUnsecuredErrorSignal(envelope));
    }

    @Test
    void envelopeWithoutAnEbmsHeaderIsNotAnErrorSignal() throws Exception {
        Element envelope = parse("<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\"><soap:Header/><soap:Body>" + SOAP_FAULT + "</soap:Body></soap:Envelope>");

        assertFalse(messageUtil.isUnsecuredErrorSignal(envelope));
    }

    @Test
    void envelopeWithTwoEbmsHeadersIsRejected() throws Exception {
        Element envelope = parse("<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                + "<soap:Header><eb:Messaging>" + ERROR_SIGNAL + "</eb:Messaging><eb:Messaging>" + RECEIPT_SIGNAL + "</eb:Messaging></soap:Header>"
                + "<soap:Body/></soap:Envelope>");

        EbMS3Exception exception = assertThrows(EbMS3Exception.class, () -> messageUtil.isUnsecuredErrorSignal(envelope));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
    }

    private Element envelope(String otherHeaderBlocks, String messagingContent, String bodyContent) throws Exception {
        return parse("<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\" xmlns:other=\"" + OTHER_NS + "\">"
                + "<soap:Header>" + otherHeaderBlocks + "<eb:Messaging>" + messagingContent + "</eb:Messaging></soap:Header>"
                + "<soap:Body>" + bodyContent + "</soap:Body>"
                + "</soap:Envelope>");
    }

    private Element messagingOf(Element envelope) {
        return (Element) envelope.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
    }

    private Element parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
    }
}
