package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.crypto.MessageSecurityPartsParser;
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
 * Tests {@link EncryptionPartsValidator}, the check of the encrypted parts that runs before WSS4J, on the envelope
 * {@code dataset/as4/security-findings/F3-encryption-decoy.xml} (finding F3).
 * <p>
 * This check reads the raw envelope and is an early check only: the tests record what it accepts and what it rejects
 * on its own. The envelope carries two attachments, {@value #GENUINE_ATTACHMENT_ID} and
 * {@value #PLAINTEXT_ATTACHMENT_ID}; {@code PartsValidatorsF1F3PayloadInjectionTest} runs both early checks on it.
 * <p>
 * The decision is taken by the single-header rule ({@code MessageUtilF1SingleMessagingHeaderTest}) and, after WSS4J, by
 * {@code VerifiedSecurityPartsValidator} ({@code VerifiedSecurityPartsValidatorF1EndToEndWss4jTest},
 * {@code VerifiedSecurityPartsValidatorF1F3Test}), which reject this envelope.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class EncryptionPartsValidatorF3InjectionTest {

    private static final String ATTACKER_WRAPPER_NS = "urn:attacker:wrapper";
    private static final String ENCRYPTION_PARTS = "{}cid:Attachments;";

    private static final String ENVELOPE_RESOURCE = "dataset/as4/security-findings/F3-encryption-decoy.xml";

    private static final String GENUINE_ATTACHMENT_ID = "genuine-attachment";

    private static final String PLAINTEXT_ATTACHMENT_ID = "plaintext-attachment";

    private final EncryptionPartsValidator encryptionPartsValidator =
            new EncryptionPartsValidator(new SoapSecurityUtil(), new MessageSecurityPartsParser());

    @Test
    void plaintextAttachmentPassesWhenADecoyEncryptedDataNamesIt() throws Exception {
        Element envelope = loadEnvelope();

        encryptionPartsValidator.validateEncryptionParts(
                soapMessageWithAttachments(GENUINE_ATTACHMENT_ID, PLAINTEXT_ATTACHMENT_ID),
                envelope,
                encryptionConfiguration(),
                true,
                "messageId");
        // No exception: the early check alone accepts this envelope.
    }

    @Test
    void control_plaintextAttachmentRejectedWithoutTheDecoy() throws Exception {
        Element envelope = loadEnvelope();
        removeDecoyWrapper(envelope);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                encryptionPartsValidator.validateEncryptionParts(
                        soapMessageWithAttachments(GENUINE_ATTACHMENT_ID, PLAINTEXT_ATTACHMENT_ID),
                        envelope,
                        encryptionConfiguration(),
                        true,
                        "messageId"));

        Assertions.assertTrue(exception.getMessage().contains("Attachment not encrypted"),
                "Control: without the decoy the plaintext attachment is rejected, got: " + exception.getMessage());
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
     * Removes the extra header block of the envelope, to produce the control case.
     */
    private void removeDecoyWrapper(Element envelope) {
        NodeList wrapperNodes = envelope.getElementsByTagNameNS(ATTACKER_WRAPPER_NS, "Wrapper");
        if (wrapperNodes.getLength() == 0) {
            throw new IllegalStateException("Decoy wrapper not found in envelope " + ENVELOPE_RESOURCE);
        }
        Element wrapperElement = (Element) wrapperNodes.item(0);
        wrapperElement.getParentNode().removeChild(wrapperElement);
    }

    private SecurityProfileConfiguration encryptionConfiguration() {
        return new SecurityProfileConfiguration()
                .encryptionEnabled(true)
                .encryptionInEncryptionParts(ENCRYPTION_PARTS);
    }

    private SoapMessage soapMessageWithAttachments(String... attachmentIds) {
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        List<Attachment> attachments = new ArrayList<>();
        for (String attachmentId : attachmentIds) {
            attachments.add(new AttachmentImpl(attachmentId));
        }
        soapMessage.setAttachments(attachments);
        return soapMessage;
    }
}
