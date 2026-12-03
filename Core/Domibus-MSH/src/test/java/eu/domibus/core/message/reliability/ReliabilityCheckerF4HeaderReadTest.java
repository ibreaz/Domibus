package eu.domibus.core.message.reliability;

import eu.domibus.core.util.DomibusDomUtil;
import eu.domibus.core.util.MessageUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.InputStream;

/**
 * Regression test for a detail of security finding F4 at
 * {@link ReliabilityChecker#getNonRepudiationDetailsNodeFromReceipt}: the proof of a receipt is read only from inside
 * the receipt, at {@code eb:Messaging/eb:SignalMessage/eb:Receipt}, never from anywhere else in the response. That
 * element is inside the header block the signature of the receipt covers.
 * <p>
 * The response envelope is {@code dataset/as4/security-findings/F4-forged-receipt.xml}, which carries a
 * {@code NonRepudiationInformation} in two places. The full {@code check(...)} path is in
 * {@code ReliabilityCheckerF4EndToEndWss4jTest}.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class ReliabilityCheckerF4HeaderReadTest {

    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String NRR_NS = "http://docs.oasis-open.org/ebxml-bp/ebbp-signals-2.0";

    private static final String ENVELOPE_RESOURCE = "dataset/as4/security-findings/F4-forged-receipt.xml";

    private static final String OTHER_MESSAGE_MESSAGING_URI = "#y-messaging";

    private final ReliabilityChecker reliabilityChecker = new ReliabilityChecker();

    @BeforeEach
    void setUp() {
        // finding the ebMS header of the response uses no collaborator of MessageUtil
        reliabilityChecker.messageUtil = new MessageUtil(null, null, null, null, null, null, null, null);
        reliabilityChecker.domibusDomUtil = new DomibusDomUtil();
    }

    @Test
    void injectedNonRepudiationInformationIsNotRead_theOneOfTheGenuineReceiptIs() throws Exception {
        SOAPMessage response = toSoapMessage(loadEnvelope());

        Node selected = reliabilityChecker.getNonRepudiationDetailsNodeFromReceipt(response, "messageId");

        Assertions.assertEquals(OTHER_MESSAGE_MESSAGING_URI, firstReferenceUri(selected),
                "F4: the NonRepudiationInformation injected first in the header (held message X) must not be read; the one "
                        + "inside the genuine receipt (message Y) is the proof of the receipt");
        Assertions.assertEquals("Receipt", selected.getParentNode().getLocalName());
    }

    @Test
    void control_withoutTheInjectedBlockTheGenuineReceiptsNonRepudiationInformationIsRead() throws Exception {
        Document envelope = loadEnvelope();
        removeInjectedNonRepudiationInformation(envelope);
        SOAPMessage response = toSoapMessage(envelope);

        Node selected = reliabilityChecker.getNonRepudiationDetailsNodeFromReceipt(response, "messageId");

        Assertions.assertEquals(OTHER_MESSAGE_MESSAGING_URI, firstReferenceUri(selected),
                "Control: with no injected block, the NonRepudiationInformation inside the genuine receipt (message Y) is read");
    }

    private String firstReferenceUri(Node nonRepudiationInformation) {
        NodeList references = ((Element) nonRepudiationInformation).getElementsByTagNameNS(DS_NS, "Reference");
        return ((Element) references.item(0)).getAttribute("URI");
    }

    /**
     * Removes the {@code NonRepudiationInformation} that is a direct child of the SOAP header, as opposed to the one
     * inside the {@code eb:Receipt}.
     */
    private void removeInjectedNonRepudiationInformation(Document envelope) {
        NodeList nodes = envelope.getElementsByTagNameNS(NRR_NS, "NonRepudiationInformation");
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if ("Header".equals(node.getParentNode().getLocalName())) {
                node.getParentNode().removeChild(node);
                return;
            }
        }
        throw new IllegalStateException("Injected NonRepudiationInformation not found in envelope " + ENVELOPE_RESOURCE);
    }

    private Document loadEnvelope() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(ENVELOPE_RESOURCE)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + ENVELOPE_RESOURCE);
            }
            return builder.parse(inputStream);
        }
    }

    /**
     * Wraps the envelope in a SOAP 1.2 {@link SOAPMessage}, so
     * {@link ReliabilityChecker#getNonRepudiationDetailsNodeFromReceipt} reads it exactly as it would a received receipt.
     */
    private SOAPMessage toSoapMessage(Document document) throws Exception {
        SOAPMessage response = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        response.getSOAPPart().setContent(new DOMSource(document));
        response.saveChanges();
        return response;
    }
}
