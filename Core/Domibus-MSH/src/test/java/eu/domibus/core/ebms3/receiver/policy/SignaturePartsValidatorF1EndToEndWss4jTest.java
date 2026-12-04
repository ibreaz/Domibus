package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.ElementPart;
import eu.domibus.api.security.MessageSecurityParts;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.util.SoapSecurityUtil;
import eu.domibus.test.common.PKIUtil;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.engine.WSSecurityEngine;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.apache.wss4j.dom.message.WSSecSignature;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Tests {@link SignaturePartsValidator}, the check of the signed parts that runs before WSS4J, together with the real
 * WSS4J library (the version Domibus ships) for signing and verification (finding F1).
 * <p>
 * The envelopes are built and signed at runtime. The tests compare what WSS4J verified with what the early check
 * accepts on the same envelope, and record that the early check is not the decision: it reads the raw envelope. The
 * controls show what WSS4J and the early check each reject on their own.
 * <p>
 * The decision is taken by the single-header rule ({@code MessageUtilF1SingleMessagingHeaderTest}) and, after WSS4J, by
 * {@code VerifiedSecurityPartsValidator} ({@code VerifiedSecurityPartsValidatorF1EndToEndWss4jTest},
 * {@code VerifiedSecurityPartsValidatorF1F3Test}).
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class SignaturePartsValidatorF1EndToEndWss4jTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";
    // AS4 / eDelivery mandates exclusive XML canonicalization.
    private static final String C14N_EXCLUSIVE = "http://www.w3.org/2001/10/xml-exc-c14n#";

    private static final String SIGNATURE_PARTS = "{Element}{" + SOAP_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";
    private static final String KEY_ALIAS = "blue_gw_signer";
    private static final String KEY_PASSWORD = "test123";

    private final PKIUtil pkiUtil = new PKIUtil();

    private final SignaturePartsValidator signaturePartsValidator = new SignaturePartsValidator(new SoapSecurityUtil());

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        WSSConfig.init();
    }

    @Test
    void wrappedEnvelope_wss4jStillValid_butCoverageDivergesFromProcessedHeader_andPartsCheckPasses() throws Exception {
        Crypto crypto = buildCrypto();
        Document wrapped = prependForgedMessaging(buildSignedDocument(crypto), true);

        // (1) WSS4J reports a valid signature on this envelope.
        WSHandlerResult wrappedResult = verify(wrapped, crypto);
        String wss4jProtected = protectedMessagingRecipient(wrappedResult);

        // (2) The first eb:Messaging of the envelope is not the element WSS4J verified.
        String domibusProcessed = firstMessagingRecipient(wrapped);

        assertEquals("original", wss4jProtected, "F1: WSS4J verified the genuinely-signed original Messaging");
        assertEquals("attacker", domibusProcessed, "F1: Domibus processes the forged first Messaging");
        assertNotEquals(wss4jProtected, domibusProcessed,
                "F1 root cause: the signature-covered header and the processed header are different elements");

        // (3) The early check alone accepts this envelope.
        signaturePartsValidator.validateSignatureParts(
                emptySoapMessage(), wrapped.getDocumentElement(), signatureConfiguration(), false, "messageId");
    }

    @Test
    void control_naiveInPlaceEditIsRejectedByWss4j() throws Exception {
        Crypto crypto = buildCrypto();
        Document signed = buildSignedDocument(crypto);

        // Change the content of the signed Messaging in place.
        Element messaging = (Element) signed.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
        Element finalRecipient = (Element) messaging.getElementsByTagNameNS(EBMS_NS, "FinalRecipient").item(0);
        finalRecipient.setTextContent("attacker");

        WSSecurityException exception = Assertions.assertThrows(WSSecurityException.class, () -> verify(signed, crypto));
        assertNotNull(exception.getMessage(),
                "Control: WSS4J rejects a naive in-place edit of the signed header (digest mismatch)");
    }

    @Test
    void control_wrappingWithoutDecoySignatureIsRejectedByDomibus() throws Exception {
        Crypto crypto = buildCrypto();
        Document wrappedNoDecoy = prependForgedMessaging(buildSignedDocument(crypto), false);

        // WSS4J alone still accepts it (the original is intact)...
        WSHandlerResult result = verify(wrappedNoDecoy, crypto);
        assertEquals("original", protectedMessagingRecipient(result));

        // ...but without the second signature, the early check rejects the envelope.
        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                signaturePartsValidator.validateSignatureParts(
                        emptySoapMessage(), wrappedNoDecoy.getDocumentElement(), signatureConfiguration(), false, "messageId"));
        Assertions.assertTrue(exception.getMessage().contains("Required signature part not signed"),
                "Control: wrapping without the decoy reference is rejected by Domibus, got: " + exception.getMessage());
        Assertions.assertTrue(exception.getMessage().contains("Messaging"));
    }

    // --- signing -----------------------------------------------------------------------------------------------------

    private Document buildSignedDocument(Crypto crypto) throws Exception {
        Document document = newDocument();
        Element envelope = document.createElementNS(SOAP_NS, "soap:Envelope");
        document.appendChild(envelope);
        Element header = document.createElementNS(SOAP_NS, "soap:Header");
        envelope.appendChild(header);

        Element messaging = document.createElementNS(EBMS_NS, "eb:Messaging");
        setWsuId(messaging, "original-messaging");
        Element userMessage = document.createElementNS(EBMS_NS, "eb:UserMessage");
        Element finalRecipient = document.createElementNS(EBMS_NS, "eb:FinalRecipient");
        finalRecipient.setTextContent("original");
        userMessage.appendChild(finalRecipient);
        messaging.appendChild(userMessage);
        header.appendChild(messaging);

        Element body = document.createElementNS(SOAP_NS, "soap:Body");
        setWsuId(body, "the-body");
        body.appendChild(document.createElementNS(EBMS_NS, "eb:Payload"));
        envelope.appendChild(body);

        WSSecHeader secHeader = new WSSecHeader(document);
        secHeader.insertSecurityHeader();

        WSSecSignature signature = new WSSecSignature(secHeader);
        signature.setUserInfo(KEY_ALIAS, KEY_PASSWORD);
        signature.setKeyIdentifierType(WSConstants.BST_DIRECT_REFERENCE);
        signature.setSignatureAlgorithm(RSA_SHA256);
        signature.setDigestAlgo(SHA256);
        signature.setSigCanonicalization(C14N_EXCLUSIVE);
        List<WSEncryptionPart> parts = signature.getParts();
        parts.add(new WSEncryptionPart("Messaging", EBMS_NS, "Element"));
        parts.add(new WSEncryptionPart("Body", SOAP_NS, "Element"));

        return signature.build(crypto);
    }

    // --- envelope variants -----------------------------------------------------------------------------------------------

    /**
     * Adds a second {@code eb:Messaging} as the first header child of the signed envelope and, optionally, a second
     * {@code ds:Signature} outside {@code wsse:Security}. Operates on the live signed DOM.
     */
    private Document prependForgedMessaging(Document signed, boolean withDecoySignature) {
        Element header = (Element) signed.getElementsByTagNameNS(SOAP_NS, "Header").item(0);
        Element originalMessaging = (Element) signed.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);

        Element forgedMessaging = (Element) originalMessaging.cloneNode(true);
        setWsuId(forgedMessaging, "forged-messaging");
        Element forgedFinalRecipient = (Element) forgedMessaging.getElementsByTagNameNS(EBMS_NS, "FinalRecipient").item(0);
        forgedFinalRecipient.setTextContent("attacker");

        header.insertBefore(forgedMessaging, header.getFirstChild());

        if (withDecoySignature) {
            Element decoySignature = signed.createElementNS(DS_NS, "ds:Signature");
            Element signedInfo = signed.createElementNS(DS_NS, "ds:SignedInfo");
            signedInfo.appendChild(decoyReference(signed, "#forged-messaging"));
            signedInfo.appendChild(decoyReference(signed, "#the-body"));
            decoySignature.appendChild(signedInfo);
            header.appendChild(decoySignature);
        }

        return signed;
    }

    private Element decoyReference(Document document, String uri) {
        Element reference = document.createElementNS(DS_NS, "ds:Reference");
        reference.setAttribute("URI", uri);
        return reference;
    }

    // --- verification ------------------------------------------------------------------------------------------------

    private WSHandlerResult verify(Document document, Crypto crypto) throws WSSecurityException {
        WSSecurityEngine engine = new WSSecurityEngine();
        RequestData requestData = new RequestData();
        requestData.setWssConfig(WSSConfig.getNewInstance());
        requestData.setSigVerCrypto(crypto);
        return engine.processSecurityHeader(document, requestData);
    }

    /**
     * Returns the finalRecipient text of the {@code eb:Messaging} element that WSS4J actually protected with the
     * verified signature.
     */
    private String protectedMessagingRecipient(WSHandlerResult result) {
        for (WSSecurityEngineResult engineResult : result.getResults()) {
            Integer action = (Integer) engineResult.get(WSSecurityEngineResult.TAG_ACTION);
            if (action == null || action != WSConstants.SIGN) {
                continue;
            }
            @SuppressWarnings("unchecked")
            List<WSDataRef> dataRefs = (List<WSDataRef>) engineResult.get(WSSecurityEngineResult.TAG_DATA_REF_URIS);
            if (dataRefs == null) {
                continue;
            }
            for (WSDataRef dataRef : dataRefs) {
                Element protectedElement = dataRef.getProtectedElement();
                if (protectedElement != null && "Messaging".equals(protectedElement.getLocalName())) {
                    NodeList recipients = protectedElement.getElementsByTagNameNS(EBMS_NS, "FinalRecipient");
                    if (recipients.getLength() > 0) {
                        return recipients.item(0).getTextContent();
                    }
                }
            }
        }
        return null;
    }

    /**
     * Returns the finalRecipient of the first {@code eb:Messaging} - the copy Domibus processes
     * ({@code SoapServiceImpl.getMessagingNode} uses {@code getElementsByTagNameNS(...).item(0)}).
     */
    private String firstMessagingRecipient(Document document) {
        Element messaging = (Element) document.getElementsByTagNameNS(EBMS_NS, "Messaging").item(0);
        Element recipient = (Element) messaging.getElementsByTagNameNS(EBMS_NS, "FinalRecipient").item(0);
        return recipient.getTextContent();
    }

    // --- crypto / helpers --------------------------------------------------------------------------------------------

    private Crypto buildCrypto() throws Exception {
        KeyPair keyPair = PKIUtil.generateKeyPair();
        // self-signed certificate bound to our keypair, so the private key matches the published certificate
        X509Certificate certificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(42), "CN=" + KEY_ALIAS,
                new Date(System.currentTimeMillis() - 86_400_000L),
                new Date(System.currentTimeMillis() + 86_400_000L),
                keyPair);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(KEY_ALIAS, keyPair.getPrivate(), KEY_PASSWORD.toCharArray(),
                new java.security.cert.Certificate[]{certificate});

        Merlin merlin = new Merlin();
        merlin.setKeyStore(keyStore);
        merlin.setTrustStore(keyStore);
        return merlin;
    }

    private SecurityProfileConfiguration signatureConfiguration() {
        MessageSecurityParts signatureParts = new MessageSecurityParts();
        signatureParts.setAttachmentsRequired(false);
        signatureParts.addElementPart(new ElementPart(SOAP_NS, "Body", "Element"));
        signatureParts.addElementPart(new ElementPart(EBMS_NS, "Messaging", "Element"));
        return new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signatureInSignedPartsRawValue(SIGNATURE_PARTS)
                .signatureInSignedParts(signatureParts);
    }

    private SoapMessage emptySoapMessage() {
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        soapMessage.setAttachments(new ArrayList<>(Collections.emptyList()));
        return soapMessage;
    }

    private void setWsuId(Element element, String id) {
        element.setAttributeNS(WSU_NS, "wsu:Id", id);
        element.setIdAttributeNS(WSU_NS, "Id", true);
    }

    private Document newDocument() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.newDocument();
    }
}
