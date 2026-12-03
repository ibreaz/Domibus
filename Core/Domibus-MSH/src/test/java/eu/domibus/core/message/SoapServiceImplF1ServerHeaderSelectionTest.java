package eu.domibus.core.message;

import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.util.MessageUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

/**
 * Regression test for finding F1 at {@link SoapServiceImpl#getMessageWithSecurityProfileMetadata}. This is the method
 * {@code SetPolicyInServerInterceptor} (incoming user messages and pull requests) and
 * {@code SetPolicyInClientInterceptor} (pulled messages and receipts) use, before WS-Security verification, to obtain
 * the {@code eb:Messaging} header that Domibus then processes.
 * <p>
 * It rejects an envelope that does not have exactly one {@code eb:Messaging} header block. Two layouts are tested,
 * built from {@code dataset/as4/security-findings/F1-signature-wrapping.xml}: the file as it is, and a variant derived
 * from it. The control keeps a single header and shows it is the one handed on for processing.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class SoapServiceImplF1ServerHeaderSelectionTest {

    private static final String ENVELOPE_RESOURCE = "dataset/as4/security-findings/F1-signature-wrapping.xml";

    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String WRAPPER_NS = "urn:attacker:wrapper";

    private static final String FORGED_ID = "forged-messaging";
    private static final String ORIGINAL_ID = "original-messaging";

    /** The real header lookup; only the unmarshalling of the selected header is stubbed out. */
    @Spy
    protected MessageUtil messageUtil = new MessageUtil(null, null, null, null, null, null, null, null);

    @InjectMocks
    private SoapServiceImpl soapService;

    @Test
    void wrappedEnvelope_isRejected() throws Exception {
        Element envelope = loadEnvelope().getDocumentElement();

        assertRejectedForMoreThanOneMessagingHeader(envelope);
    }

    @Test
    void invertedLayout_forgedHeaderWrappedBeforeTheUntouchedSignedOriginal_isRejected() throws Exception {
        Document document = loadEnvelope();
        invertLayout(document);

        assertRejectedForMoreThanOneMessagingHeader(document.getDocumentElement());
    }

    @Test
    void control_genuineLayout_theSingleHeaderIsProcessed() throws Exception {
        Document document = loadEnvelope();
        restoreGenuineLayout(document);
        Element envelope = document.getDocumentElement();
        doReturn(null).when(messageUtil).getMessagingAndSecurityProfileMetadataWithDom(any(), any());

        soapService.getMessageWithSecurityProfileMetadata(envelope);

        ArgumentCaptor<Node> messagingNode = ArgumentCaptor.forClass(Node.class);
        verify(messageUtil).getMessagingAndSecurityProfileMetadataWithDom(eq(envelope), messagingNode.capture());
        assertEquals(ORIGINAL_ID, ((Element) messagingNode.getValue()).getAttributeNS(WSU_NS, "Id"),
                "Control: the single, genuinely signed header is the one processed");
    }

    private void assertRejectedForMoreThanOneMessagingHeader(Element envelope) {
        EbMS3Exception exception = assertThrows(EbMS3Exception.class, () -> soapService.getMessageWithSecurityProfileMetadata(envelope),
                "F1: an envelope with a forged eb:Messaging next to the signed one must be rejected");
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
    }

    /**
     * Derives the second layout from the envelope: the two {@code eb:Messaging} elements swap their places.
     */
    private void invertLayout(Document document) {
        Element header = (Element) document.getDocumentElement().getElementsByTagNameNS("*", "Header").item(0);
        Element wrapper = (Element) document.getElementsByTagNameNS(WRAPPER_NS, "Wrapper").item(0);
        Element original = messagingWithId(document, ORIGINAL_ID);
        Element forged = messagingWithId(document, FORGED_ID);

        header.insertBefore(original, wrapper);
        wrapper.appendChild(forged);
        header.insertBefore(wrapper, header.getFirstChild());
        removeDecoySignature(document);
    }

    private void restoreGenuineLayout(Document document) {
        Element wrapper = (Element) document.getElementsByTagNameNS(WRAPPER_NS, "Wrapper").item(0);
        Element original = messagingWithId(document, ORIGINAL_ID);
        Element forged = messagingWithId(document, FORGED_ID);

        Node header = wrapper.getParentNode();
        header.insertBefore(original, wrapper);
        header.removeChild(wrapper);
        header.removeChild(forged);
        removeDecoySignature(document);
    }

    private void removeDecoySignature(Document document) {
        NodeList signatures = document.getElementsByTagNameNS(DS_NS, "Signature");
        for (int i = 0; i < signatures.getLength(); i++) {
            Element signature = (Element) signatures.item(i);
            if ("SIG-decoy".equals(signature.getAttribute("Id"))) {
                signature.getParentNode().removeChild(signature);
                return;
            }
        }
    }

    private Element messagingWithId(Document document, String wsuId) {
        NodeList messagingElements = document.getElementsByTagNameNS(EBMS_NS, "Messaging");
        for (int i = 0; i < messagingElements.getLength(); i++) {
            Element messaging = (Element) messagingElements.item(i);
            if (wsuId.equals(messaging.getAttributeNS(WSU_NS, "Id"))) {
                return messaging;
            }
        }
        throw new IllegalStateException("eb:Messaging with wsu:Id " + wsuId + " not found in " + ENVELOPE_RESOURCE);
    }

    private Document loadEnvelope() throws Exception {
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(ENVELOPE_RESOURCE)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + ENVELOPE_RESOURCE);
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(inputStream);
        }
    }
}
