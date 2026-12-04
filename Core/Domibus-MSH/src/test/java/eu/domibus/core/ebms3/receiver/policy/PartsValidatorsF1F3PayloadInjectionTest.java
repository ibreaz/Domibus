package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.ElementPart;
import eu.domibus.api.security.MessageSecurityParts;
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

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the two checks that run on an incoming user message before WSS4J, {@link SignaturePartsValidator} and
 * {@link EncryptionPartsValidator}, on the envelope {@code dataset/as4/security-findings/F3-encryption-decoy.xml}
 * (finding F1 with F3).
 * <p>
 * Both checks read the raw envelope and are early checks only: the tests record what they accept on their own, and the
 * controls show what each of them rejects when a part of the envelope is removed. The encryption half alone, with real
 * WSS4J crypto, is in {@code EncryptionPartsValidatorF3EndToEndWss4jTest}.
 * <p>
 * The decision is taken by the single-header rule ({@code MessageUtilF1SingleMessagingHeaderTest}) and, after WSS4J, by
 * {@code VerifiedSecurityPartsValidator} ({@code VerifiedSecurityPartsValidatorF1EndToEndWss4jTest},
 * {@code VerifiedSecurityPartsValidatorF1F3Test}), which reject this envelope.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class PartsValidatorsF1F3PayloadInjectionTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String ENCRYPTION_DECOY_NS = "urn:attacker:wrapper";

    private static final String SIGNATURE_PARTS = "{}cid:Attachments;{Element}{" + SOAP_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";
    private static final String ENCRYPTION_PARTS = "{}cid:Attachments;";

    private static final String ENVELOPE_RESOURCE = "dataset/as4/security-findings/F3-encryption-decoy.xml";

    private static final String GENUINE_ATTACHMENT_ID = "genuine-attachment";
    private static final String PLAINTEXT_ATTACHMENT_ID = "plaintext-attachment";

    private final SignaturePartsValidator signaturePartsValidator = new SignaturePartsValidator(new SoapSecurityUtil());

    private final EncryptionPartsValidator encryptionPartsValidator =
            new EncryptionPartsValidator(new SoapSecurityUtil(), new MessageSecurityPartsParser());

    @Test
    void injectedPlaintextPartPassesBothPreChecks() throws Exception {
        Element envelope = loadEnvelope().getDocumentElement();

        // The first eb:Messaging in document order lists the second attachment.
        Element processedHeader = (Element) envelope.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
        assertEquals("forged-messaging", processedHeader.getAttributeNS(WSU_NS, "Id"));
        assertTrue(listsPart(processedHeader, "cid:" + PLAINTEXT_ATTACHMENT_ID),
                "The processed header lists the injected plaintext attachment");

        signaturePartsValidator.validateSignatureParts(message(), envelope, signatureConfiguration(), true, "messageId");
        encryptionPartsValidator.validateEncryptionParts(message(), envelope, encryptionConfiguration(), true, "messageId");
        // No exception: F1 + F3 - the plaintext, unsigned part is accepted as signed and encrypted.
    }

    @Test
    void control_withoutTheDecoySignatureTheSignedPartsCheckRejects() throws Exception {
        Document document = loadEnvelope();
        removeDecoySignature(document);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                signaturePartsValidator.validateSignatureParts(message(), document.getDocumentElement(), signatureConfiguration(), true, "messageId"));
        assertTrue(exception.getMessage().contains("Required signature part not signed"),
                "Control: without the decoy signature, the forged header and the injected part are not signed, got: " + exception.getMessage());
    }

    @Test
    void control_withoutTheDecoyEncryptionTheEncryptionCheckRejects() throws Exception {
        Document document = loadEnvelope();
        removeDecoyEncryption(document);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                encryptionPartsValidator.validateEncryptionParts(message(), document.getDocumentElement(), encryptionConfiguration(), true, "messageId"));
        assertTrue(exception.getMessage().contains("Attachment not encrypted"),
                "Control: without the decoy encryption, the injected part is rejected as not encrypted, got: " + exception.getMessage());
    }

    private boolean listsPart(Element messaging, String href) {
        NodeList partInfos = messaging.getElementsByTagNameNS(EBMS_NS, "PartInfo");
        for (int i = 0; i < partInfos.getLength(); i++) {
            if (href.equals(((Element) partInfos.item(i)).getAttribute("href"))) {
                return true;
            }
        }
        return false;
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
        throw new IllegalStateException("Decoy signature not found in " + ENVELOPE_RESOURCE);
    }

    private void removeDecoyEncryption(Document document) {
        Element decoy = (Element) document.getElementsByTagNameNS(ENCRYPTION_DECOY_NS, "Wrapper").item(0);
        if (decoy == null) {
            throw new IllegalStateException("Decoy encryption block not found in " + ENVELOPE_RESOURCE);
        }
        decoy.getParentNode().removeChild(decoy);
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

    private SecurityProfileConfiguration encryptionConfiguration() {
        return new SecurityProfileConfiguration()
                .encryptionEnabled(true)
                .encryptionInEncryptionParts(ENCRYPTION_PARTS);
    }

    /** The received message carries both MIME parts. */
    private SoapMessage message() {
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        List<Attachment> attachments = new ArrayList<>();
        attachments.add(new AttachmentImpl(GENUINE_ATTACHMENT_ID));
        attachments.add(new AttachmentImpl(PLAINTEXT_ATTACHMENT_ID));
        soapMessage.setAttachments(attachments);
        return soapMessage;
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
