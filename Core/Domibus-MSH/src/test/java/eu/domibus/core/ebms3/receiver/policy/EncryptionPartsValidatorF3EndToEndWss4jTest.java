package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.crypto.MessageSecurityPartsParser;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.interceptor.VerifiedSecurityResultsProvider;
import eu.domibus.core.util.SoapSecurityUtil;
import eu.domibus.test.common.PKIUtil;
import org.apache.commons.io.IOUtils;
import org.apache.cxf.attachment.AttachmentImpl;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.Attachment;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.common.ext.AttachmentRequestCallback;
import org.apache.wss4j.common.ext.AttachmentResultCallback;
import org.apache.wss4j.common.ext.WSPasswordCallback;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.engine.WSSecurityEngine;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.apache.wss4j.dom.message.WSSecEncrypt;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.security.auth.callback.Callback;
import javax.security.auth.callback.CallbackHandler;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Regression test for security finding F3, driving the real WSS4J library (the version Domibus ships) for attachment
 * encryption and decryption, plus Domibus's real {@link EncryptionPartsValidator} and
 * {@link VerifiedSecurityPartsValidator}.
 * <p>
 * One attachment is encrypted with WSS4J (AES-128-GCM, RSA-OAEP key transport) and the message carries a second
 * attachment that is not. The test shows:
 * <ul>
 *   <li>what the early check, {@code EncryptionPartsValidator}, which reads the raw envelope, accepts on its own;</li>
 *   <li>that WSS4J decrypts the first attachment only;</li>
 *   <li>that {@code VerifiedSecurityPartsValidator}, which decides on WSS4J's decryption results, rejects the second
 *       attachment, and accepts the message when only the first attachment is present.</li>
 * </ul>
 * The control shows what the early check rejects on its own.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class EncryptionPartsValidatorF3EndToEndWss4jTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String ENC_NS = "http://www.w3.org/2001/04/xmlenc#";

    private static final String AES_128_GCM = "http://www.w3.org/2009/xmlenc11#aes128-gcm";
    private static final String RSA_OAEP = "http://www.w3.org/2009/xmlenc11#rsa-oaep";
    private static final String ENCRYPTION_PARTS = "{}cid:Attachments;";

    private static final String RECIPIENT_ALIAS = "recipient_gw";
    private static final String KEY_PASSWORD = "test123";
    private static final String GENUINE_ATTACHMENT_ID = "genuine-attachment";
    private static final String PLAINTEXT_ATTACHMENT_ID = "plaintext-attachment";

    private final PKIUtil pkiUtil = new PKIUtil();

    private final EncryptionPartsValidator encryptionPartsValidator =
            new EncryptionPartsValidator(new SoapSecurityUtil(), new MessageSecurityPartsParser());

    // validateDecryptedParts does not look for the ebMS header, so no MessageUtil is needed
    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator =
            new VerifiedSecurityPartsValidator(new VerifiedSecurityResultsProvider(), new MessageSecurityPartsParser(), null);

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        WSSConfig.init();
    }

    @Test
    void plaintextAttachmentPassesThePreCheckButIsRejectedOnWss4jDecryptionResults() throws Exception {
        Crypto crypto = buildCrypto();

        // Genuinely encrypt one attachment with WSS4J.
        EncryptAttachmentCallbackHandler encryptHandler =
                new EncryptAttachmentCallbackHandler(GENUINE_ATTACHMENT_ID, "GENUINE-SECRET-PAYLOAD".getBytes(StandardCharsets.UTF_8));
        Document encrypted = buildEncryptedDocument(crypto, encryptHandler);

        // Extra encryption elements are added in a header of their own.
        injectDecoyForPlaintextAttachment(encrypted);

        // The early check runs on the raw received envelope, before WSS4J. No exception: on its own it accepts both
        // attachments.
        encryptionPartsValidator.validateEncryptionParts(
                soapMessageWithAttachments(GENUINE_ATTACHMENT_ID, PLAINTEXT_ATTACHMENT_ID),
                encrypted.getDocumentElement(), encryptionConfiguration(), true, "messageId");

        // WSS4J decryption (which consumes the EncryptedData from the DOM) decrypts the first attachment only, so the
        // second attachment is not among the attachments WSS4J decrypted.
        DecryptAttachmentCallbackHandler decryptHandler = new DecryptAttachmentCallbackHandler(encryptHandler.encryptedAttachments());
        WSHandlerResult wss4jResult = decrypt(encrypted, crypto, decryptHandler);
        Set<String> wss4jDecrypted = decryptHandler.decryptedAttachmentIds();

        Assertions.assertTrue(contains(wss4jDecrypted, GENUINE_ATTACHMENT_ID),
                "WSS4J decrypted the genuine attachment");
        Assertions.assertFalse(contains(wss4jDecrypted, PLAINTEXT_ATTACHMENT_ID),
                "WSS4J never decrypted the plaintext attachment that the pre-check accepted");

        // The decision is taken after WSS4J, on its decryption results: the plaintext attachment is rejected.
        SoapMessage receivedMessage = soapMessageWithAttachments(GENUINE_ATTACHMENT_ID, PLAINTEXT_ATTACHMENT_ID);
        receivedMessage.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(wss4jResult));
        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                verifiedSecurityPartsValidator.validateDecryptedParts(receivedMessage, encrypted.getDocumentElement(), encryptionConfiguration(), "messageId"));
        Assertions.assertTrue(exception.getMessage().contains("Attachment not encrypted: " + PLAINTEXT_ATTACHMENT_ID),
                "F3: an attachment WSS4J did not decrypt must be rejected, got: " + exception.getMessage());
    }

    @Test
    void messageWithOnlyTheGenuinelyEncryptedAttachmentIsAccepted() throws Exception {
        Crypto crypto = buildCrypto();
        EncryptAttachmentCallbackHandler encryptHandler =
                new EncryptAttachmentCallbackHandler(GENUINE_ATTACHMENT_ID, "GENUINE-SECRET-PAYLOAD".getBytes(StandardCharsets.UTF_8));
        Document encrypted = buildEncryptedDocument(crypto, encryptHandler);

        DecryptAttachmentCallbackHandler decryptHandler = new DecryptAttachmentCallbackHandler(encryptHandler.encryptedAttachments());
        WSHandlerResult wss4jResult = decrypt(encrypted, crypto, decryptHandler);

        SoapMessage receivedMessage = soapMessageWithAttachments(GENUINE_ATTACHMENT_ID);
        receivedMessage.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(wss4jResult));
        Assertions.assertDoesNotThrow(() ->
                verifiedSecurityPartsValidator.validateDecryptedParts(receivedMessage, encrypted.getDocumentElement(), encryptionConfiguration(), "messageId"));
    }

    @Test
    void control_withoutDecoy_plaintextAttachmentRejected() throws Exception {
        Crypto crypto = buildCrypto();
        EncryptAttachmentCallbackHandler encryptHandler =
                new EncryptAttachmentCallbackHandler(GENUINE_ATTACHMENT_ID, "GENUINE-SECRET-PAYLOAD".getBytes(StandardCharsets.UTF_8));
        Document encrypted = buildEncryptedDocument(crypto, encryptHandler);

        // Without the extra encryption elements.
        Exception exception = Assertions.assertThrows(Exception.class, () ->
                encryptionPartsValidator.validateEncryptionParts(
                        soapMessageWithAttachments(GENUINE_ATTACHMENT_ID, PLAINTEXT_ATTACHMENT_ID),
                        encrypted.getDocumentElement(), encryptionConfiguration(), true, "messageId"));
        Assertions.assertTrue(exception.getMessage().contains("Attachment not encrypted"),
                "Control: without the decoy, the plaintext attachment is rejected, got: " + exception.getMessage());
    }

    // --- genuine WSS4J attachment encryption -------------------------------------------------------------------------

    private Document buildEncryptedDocument(Crypto crypto, CallbackHandler attachmentCallbackHandler) throws Exception {
        Document document = newDocument();
        Element envelope = document.createElementNS(SOAP_NS, "soap:Envelope");
        document.appendChild(envelope);
        Element header = document.createElementNS(SOAP_NS, "soap:Header");
        envelope.appendChild(header);
        Element body = document.createElementNS(SOAP_NS, "soap:Body");
        body.appendChild(document.createElementNS(EBMS_NS, "eb:Payload"));
        envelope.appendChild(body);

        WSSecHeader secHeader = new WSSecHeader(document);
        secHeader.insertSecurityHeader();

        WSSecEncrypt encrypt = new WSSecEncrypt(secHeader);
        encrypt.setUserInfo(RECIPIENT_ALIAS);
        encrypt.setKeyIdentifierType(WSConstants.ISSUER_SERIAL);
        encrypt.setSymmetricEncAlgorithm(AES_128_GCM);
        encrypt.setKeyEncAlgo(RSA_OAEP);
        encrypt.getParts().add(new WSEncryptionPart("cid:Attachments", "Content"));
        encrypt.setAttachmentCallbackHandler(attachmentCallbackHandler);

        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(128);
        SecretKey symmetricKey = keyGenerator.generateKey();

        return encrypt.build(crypto, symmetricKey);
    }

    private WSHandlerResult decrypt(Document document, Crypto crypto, CallbackHandler attachmentCallbackHandler) throws Exception {
        WSSecurityEngine engine = new WSSecurityEngine();
        RequestData requestData = new RequestData();
        requestData.setWssConfig(WSSConfig.getNewInstance());
        requestData.setDecCrypto(crypto);
        requestData.setCallbackHandler(new PrivateKeyPasswordCallbackHandler());
        requestData.setAttachmentCallbackHandler(attachmentCallbackHandler);
        return engine.processSecurityHeader(document, requestData);
    }

    // --- extra encryption elements ---------------------------------------------------------------------------------------

    private void injectDecoyForPlaintextAttachment(Document document) {
        Element header = (Element) document.getElementsByTagNameNS(SOAP_NS, "Header").item(0);
        Element wrapper = document.createElementNS("urn:attacker:wrapper", "ext:Wrapper");

        Element encryptedKey = document.createElementNS(ENC_NS, "xenc:EncryptedKey");
        Element referenceList = document.createElementNS(ENC_NS, "xenc:ReferenceList");
        Element dataReference = document.createElementNS(ENC_NS, "xenc:DataReference");
        dataReference.setAttribute("URI", "#ED-decoy");
        referenceList.appendChild(dataReference);
        encryptedKey.appendChild(referenceList);
        wrapper.appendChild(encryptedKey);

        Element encryptedData = document.createElementNS(ENC_NS, "xenc:EncryptedData");
        encryptedData.setAttribute("Id", "ED-decoy");
        encryptedData.setAttribute("Type", "http://docs.oasis-open.org/wss/oasis-wss-SwAProfile-1.1#Attachment-Content-Only");
        Element cipherData = document.createElementNS(ENC_NS, "xenc:CipherData");
        Element cipherReference = document.createElementNS(ENC_NS, "xenc:CipherReference");
        cipherReference.setAttribute("URI", "cid:" + PLAINTEXT_ATTACHMENT_ID);
        cipherData.appendChild(cipherReference);
        encryptedData.appendChild(cipherData);
        wrapper.appendChild(encryptedData);

        header.appendChild(wrapper);
    }

    // --- Domibus pre-check inputs ------------------------------------------------------------------------------------

    private SecurityProfileConfiguration encryptionConfiguration() {
        return new SecurityProfileConfiguration()
                .encryptionEnabled(true)
                .encryptionInEncryptionParts(ENCRYPTION_PARTS);
    }

    private SoapMessage soapMessageWithAttachments(String... attachmentIds) {
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        List<Attachment> attachments = new ArrayList<>();
        for (String id : attachmentIds) {
            attachments.add(new AttachmentImpl(id));
        }
        soapMessage.setAttachments(attachments);
        return soapMessage;
    }

    // --- crypto ------------------------------------------------------------------------------------------------------

    private Crypto buildCrypto() throws Exception {
        KeyPair keyPair = PKIUtil.generateKeyPair();
        X509Certificate certificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(7007), "CN=" + RECIPIENT_ALIAS,
                new Date(System.currentTimeMillis() - 86_400_000L),
                new Date(System.currentTimeMillis() + 86_400_000L),
                keyPair);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(RECIPIENT_ALIAS, keyPair.getPrivate(), KEY_PASSWORD.toCharArray(),
                new Certificate[]{certificate});

        Merlin merlin = new Merlin();
        merlin.setKeyStore(keyStore);
        merlin.setTrustStore(keyStore);
        return merlin;
    }

    private boolean contains(Set<String> ids, String id) {
        for (String candidate : ids) {
            String normalized = candidate.startsWith("cid:") ? candidate.substring(4) : candidate;
            if (normalized.equals(id)) {
                return true;
            }
        }
        return false;
    }

    private Document newDocument() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.newDocument();
    }

    // --- callback handlers -------------------------------------------------------------------------------------------

    /**
     * Supplies the plaintext attachment to WSS4J for encryption and captures each resulting encrypted attachment
     * (its ciphertext bytes and MIME headers) so it can be fed back for decryption.
     */
    private static final class EncryptAttachmentCallbackHandler implements CallbackHandler {
        private final String attachmentId;
        private final byte[] plaintext;
        private final List<org.apache.wss4j.common.ext.Attachment> encryptedAttachments = new ArrayList<>();

        EncryptAttachmentCallbackHandler(String attachmentId, byte[] plaintext) {
            this.attachmentId = attachmentId;
            this.plaintext = plaintext;
        }

        List<org.apache.wss4j.common.ext.Attachment> encryptedAttachments() {
            return encryptedAttachments;
        }

        @Override
        public void handle(Callback[] callbacks) {
            for (Callback callback : callbacks) {
                if (callback instanceof AttachmentRequestCallback request) {
                    org.apache.wss4j.common.ext.Attachment attachment = new org.apache.wss4j.common.ext.Attachment();
                    attachment.setId(attachmentId);
                    attachment.setMimeType("text/plain");
                    attachment.setSourceStream(new ByteArrayInputStream(plaintext));
                    request.setAttachments(Collections.singletonList(attachment));
                } else if (callback instanceof AttachmentResultCallback result) {
                    encryptedAttachments.add(toInMemoryAttachment(result.getAttachment()));
                }
            }
        }
    }

    /**
     * Feeds the previously-captured encrypted attachments back to WSS4J for decryption and records which attachment ids
     * WSS4J actually decrypted.
     */
    private static final class DecryptAttachmentCallbackHandler implements CallbackHandler {
        private final List<org.apache.wss4j.common.ext.Attachment> encryptedAttachments;
        private final Set<String> decryptedAttachmentIds = new HashSet<>();

        DecryptAttachmentCallbackHandler(List<org.apache.wss4j.common.ext.Attachment> encryptedAttachments) {
            this.encryptedAttachments = encryptedAttachments;
        }

        Set<String> decryptedAttachmentIds() {
            return decryptedAttachmentIds;
        }

        @Override
        public void handle(Callback[] callbacks) {
            for (Callback callback : callbacks) {
                if (callback instanceof AttachmentRequestCallback request) {
                    List<org.apache.wss4j.common.ext.Attachment> copies = new ArrayList<>();
                    for (org.apache.wss4j.common.ext.Attachment attachment : encryptedAttachments) {
                        copies.add(toInMemoryAttachment(attachment));
                    }
                    request.setAttachments(copies);
                } else if (callback instanceof AttachmentResultCallback result) {
                    decryptedAttachmentIds.add(result.getAttachmentId());
                }
            }
        }
    }

    private static final class PrivateKeyPasswordCallbackHandler implements CallbackHandler {
        @Override
        public void handle(Callback[] callbacks) {
            for (Callback callback : callbacks) {
                if (callback instanceof WSPasswordCallback passwordCallback) {
                    passwordCallback.setPassword(KEY_PASSWORD);
                }
            }
        }
    }

    /**
     * Reads an attachment's stream fully into memory so it can be supplied again (streams are single-use).
     */
    private static org.apache.wss4j.common.ext.Attachment toInMemoryAttachment(org.apache.wss4j.common.ext.Attachment source) {
        try {
            byte[] bytes = IOUtils.toByteArray(source.getSourceStream());
            org.apache.wss4j.common.ext.Attachment copy = new org.apache.wss4j.common.ext.Attachment();
            copy.setId(source.getId());
            copy.setMimeType(source.getMimeType());
            Map<String, String> headers = source.getHeaders();
            if (headers != null) {
                copy.addHeaders(new HashMap<>(headers));
            }
            copy.setSourceStream(new ByteArrayInputStream(bytes));
            return copy;
        } catch (Exception e) {
            throw new IllegalStateException("Could not buffer attachment", e);
        }
    }
}
