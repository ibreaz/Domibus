package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.ElementPart;
import eu.domibus.api.security.MessageSecurityParts;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.util.SoapSecurityUtil;
import org.apache.cxf.attachment.AttachmentImpl;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.Attachment;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Tests {@link SignaturePartsValidator}, the check of the signed parts that runs before WSS4J, on the envelope
 * {@code dataset/as4/security-findings/F1-signature-wrapping.xml} (finding F1).
 * <p>
 * This check reads the raw envelope and is an early check only: the tests record what it accepts and what it rejects
 * on its own.
 * <p>
 * The decision is taken by the single-header rule ({@code MessageUtilF1SingleMessagingHeaderTest}) and, after WSS4J, by
 * {@code VerifiedSecurityPartsValidator} ({@code VerifiedSecurityPartsValidatorF1EndToEndWss4jTest},
 * {@code VerifiedSecurityPartsValidatorF1F3Test}), which reject this envelope.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class SignaturePartsValidatorF1WrappingTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String SIGNATURE_PARTS = "{}cid:Attachments;{Element}{" + SOAP_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";

    private static final String ENVELOPE_RESOURCE = "dataset/as4/security-findings/F1-signature-wrapping.xml";

    private static final String DECOY_SIGNATURE_ID = "SIG-decoy";

    private static final String ATTACHMENT_CONTENT_ID = "attachment1";

    private final SignaturePartsValidator signaturePartsValidator = new SignaturePartsValidator(new SoapSecurityUtil());

    @Test
    void forgedMessagingHeaderPassesWhenADecoySignatureReferencesIt() throws Exception {
        Element envelope = loadEnvelope();

        signaturePartsValidator.validateSignatureParts(
                soapMessageWithAttachment(),
                envelope,
                signatureConfiguration(),
                true,
                "messageId");
        // No exception: the early check alone accepts this envelope.
    }

    @Test
    void control_forgedMessagingHeaderRejectedWithoutTheDecoySignature() throws Exception {
        Element envelope = loadEnvelope();
        removeDecoySignature(envelope);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                signaturePartsValidator.validateSignatureParts(
                        soapMessageWithAttachment(),
                        envelope,
                        signatureConfiguration(),
                        true,
                        "messageId"));

        Assertions.assertTrue(exception.getMessage().contains("Required signature part not signed"),
                "Control: without the decoy reference the forged Messaging header is rejected, got: " + exception.getMessage());
        Assertions.assertTrue(exception.getMessage().contains("Messaging"));
    }

    /**
     * Loads the envelope of the test from the classpath.
     */
    private Element loadEnvelope() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(ENVELOPE_RESOURCE)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + ENVELOPE_RESOURCE);
            }
            Document document = builder.parse(inputStream);
            return document.getDocumentElement();
        }
    }

    /**
     * Removes the signature with the id {@value #DECOY_SIGNATURE_ID} from the envelope, to produce the control case.
     */
    private void removeDecoySignature(Element envelope) {
        NodeList signatureNodes = envelope.getElementsByTagNameNS(DS_NS, "Signature");
        for (int i = 0; i < signatureNodes.getLength(); i++) {
            Element signatureElement = (Element) signatureNodes.item(i);
            if (DECOY_SIGNATURE_ID.equals(signatureElement.getAttribute("Id"))) {
                signatureElement.getParentNode().removeChild(signatureElement);
                return;
            }
        }
        throw new IllegalStateException("Decoy signature " + DECOY_SIGNATURE_ID + " not found in envelope " + ENVELOPE_RESOURCE);
    }

    private SecurityProfileConfiguration signatureConfiguration() {
        MessageSecurityParts signatureParts = new MessageSecurityParts();
        signatureParts.setAttachmentsRequired(true);
        signatureParts.addElementPart(new ElementPart(SOAP_NS, "Body", "Element"));
        signatureParts.addElementPart(new ElementPart(EBMS_NS, "Messaging", "Element"));
        return new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signatureInSignedPartsRawValue(SIGNATURE_PARTS)
                .signatureInSignedParts(signatureParts);
    }

    private SoapMessage soapMessageWithAttachment() {
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        List<Attachment> attachments = new ArrayList<>();
        attachments.add(new AttachmentImpl(ATTACHMENT_CONTENT_ID));
        soapMessage.setAttachments(attachments);
        return soapMessage;
    }
}
