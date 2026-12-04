package eu.domibus.core.util;

import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression test for finding F1 at {@link MessageUtil#getSingleMessagingElement}, the one rule Domibus uses to find
 * the ebMS header of an incoming envelope, both before WS-Security verification ({@code SoapServiceImpl}) and after it
 * ({@code VerifiedSecurityPartsValidator}), for received messages as well as for pulled messages and receipts.
 * <p>
 * The rule accepts an envelope only when it has exactly one {@code eb:Messaging} element and that element is a SOAP
 * header block. The envelopes of {@code dataset/as4/security-findings/} with two such elements are rejected; the
 * control keeps a single header block in one of them and shows it is returned.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class MessageUtilF1SingleMessagingHeaderTest {

    private static final String ENVELOPE_FOLDER = "dataset/as4/security-findings/";
    private static final String WRAPPING_ENVELOPE = "F1-signature-wrapping.xml";

    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String WRAPPER_NS = "urn:attacker:wrapper";

    private static final String FORGED_ID = "forged-messaging";
    private static final String ORIGINAL_ID = "original-messaging";

    // getSingleMessagingElement uses no collaborator
    private final MessageUtil messageUtil = new MessageUtil(null, null, null, null, null, null, null, null);

    @ParameterizedTest
    @ValueSource(strings = {WRAPPING_ENVELOPE, "F3-encryption-decoy.xml", "F4-wrapped-receipt.xml"})
    void attackEnvelopeWithAForgedAndASignedMessagingHeaderIsRejected(String envelopeFile) throws Exception {
        Element envelope = loadEnvelope(envelopeFile).getDocumentElement();

        EbMS3Exception exception = assertThrows(EbMS3Exception.class, () -> messageUtil.getSingleMessagingElement(envelope),
                "F1: an envelope with a forged eb:Messaging next to the signed one must be rejected");

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("more than one eb:Messaging"), "Unexpected rejection reason: " + exception.getMessage());
    }

    /**
     * A single header that is not a SOAP header block: it is inside another element.
     */
    @Test
    void singleMessagingHeaderNestedInAnotherElementIsRejected() throws Exception {
        Document document = loadEnvelope(WRAPPING_ENVELOPE);
        removeMessagingWithId(document, FORGED_ID);

        EbMS3Exception exception = assertThrows(EbMS3Exception.class, () -> messageUtil.getSingleMessagingElement(document.getDocumentElement()));

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains("not a SOAP header block"), "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void control_genuineLayout_theHeaderBlockIsReturned() throws Exception {
        Document document = loadEnvelope(WRAPPING_ENVELOPE);
        removeMessagingWithId(document, FORGED_ID);
        moveOriginalOutOfTheWrapper(document);

        Element messagingElement = messageUtil.getSingleMessagingElement(document.getDocumentElement());

        assertEquals(ORIGINAL_ID, messagingElement.getAttributeNS(WSU_NS, "Id"),
                "Control: the single eb:Messaging header block is returned");
    }

    @Test
    void envelopeWithoutMessagingHeaderHasNone() throws Exception {
        Document document = loadEnvelope(WRAPPING_ENVELOPE);
        removeMessagingWithId(document, FORGED_ID);
        removeMessagingWithId(document, ORIGINAL_ID);

        assertNull(messageUtil.getSingleMessagingElement(document.getDocumentElement()));
    }

    private void removeMessagingWithId(Document document, String wsuId) {
        Element messaging = messagingWithId(document, wsuId);
        messaging.getParentNode().removeChild(messaging);
    }

    /**
     * Puts the original header back in its place as a direct child of the SOAP header.
     */
    private void moveOriginalOutOfTheWrapper(Document document) {
        Element wrapper = (Element) document.getElementsByTagNameNS(WRAPPER_NS, "Wrapper").item(0);
        Element original = messagingWithId(document, ORIGINAL_ID);
        Node header = wrapper.getParentNode();
        header.insertBefore(original, wrapper);
        header.removeChild(wrapper);
    }

    private Element messagingWithId(Document document, String wsuId) {
        NodeList messagingElements = document.getElementsByTagNameNS(EBMS_NS, "Messaging");
        for (int i = 0; i < messagingElements.getLength(); i++) {
            Element messaging = (Element) messagingElements.item(i);
            if (wsuId.equals(messaging.getAttributeNS(WSU_NS, "Id"))) {
                return messaging;
            }
        }
        throw new IllegalStateException("eb:Messaging with wsu:Id " + wsuId + " not found in " + WRAPPING_ENVELOPE);
    }

    private Document loadEnvelope(String envelopeFile) throws Exception {
        String resource = ENVELOPE_FOLDER + envelopeFile;
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + resource);
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(inputStream);
        }
    }
}
