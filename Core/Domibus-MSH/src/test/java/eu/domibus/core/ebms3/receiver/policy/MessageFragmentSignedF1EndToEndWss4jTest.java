package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.security.MessageSecurityParts;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.MessageSecurityPartsParser;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.SimpleKeystorePasswordCallback;
import eu.domibus.core.ebms3.receiver.interceptor.VerifiedSecurityResultsProvider;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapSecurityUtil;
import eu.domibus.test.common.PKIUtil;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.helpers.DOMUtils;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.common.ext.AttachmentRequestCallback;
import org.apache.wss4j.common.ext.WSPasswordCallback;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.engine.WSSecurityEngine;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.HandlerAction;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.handler.WSHandler;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.security.auth.callback.Callback;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Regression test for the signature of the Split and Join {@code MessageFragment} header of a fragment message
 * (listed next to finding F1): the header must be signed, so that the group, the number and the count of a fragment
 * cannot be changed without breaking the signature.
 * <p>
 * The test signs with the real WSS4J library, driven by the configuration Domibus gives it for an outgoing message
 * ({@link SecurityProfileHelper#getOutgoingSecurityConfigurationAsMap}) with the signed parts shipped in
 * {@code domibus-default.properties}, and verifies with real WSS4J the way a message is received. It shows that:
 * <ul>
 *   <li>the {@code MessageFragment} header of a fragment is signed, and the fragment is accepted;</li>
 *   <li>a message that is not a fragment has no such header, is still signed and is still accepted;</li>
 *   <li>the ebMS header is not such a header: it is a part of every message, so an envelope without it is not signed,
 *       and is not accepted either;</li>
 *   <li>a change to the signed header breaks the signature;</li>
 *   <li>a fragment whose header is not signed, as Domibus 5.2.0 to 5.2.2 send it, is rejected, unless the receiver is
 *       configured not to require the header;</li>
 *   <li>a signed header that is not a SOAP header block, with or without another one in its place, is rejected.</li>
 * </ul>
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class MessageFragmentSignedF1EndToEndWss4jTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String MESSAGE_FRAGMENT_NS = "http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/";
    private static final String WRAPPER_NS = "urn:attacker:wrapper";

    private static final String MESSAGE_ID = "fragment-message-id";

    private static final String DEFAULT_PROPERTIES = "config/domibus-default.properties";
    private static final String OUT_SIGNATURE_PARTS_PROPERTY = "domibus.security.profile.rsa.out.signature.parts";

    /** The parts Domibus 5.2.0 to 5.2.2 sign: no {@code MessageFragment} header. */
    private static final String SIGNATURE_PARTS_WITHOUT_MESSAGE_FRAGMENT =
            "{}cid:Attachments;{Element}{" + SOAP_NS + "}Body;{Element}{" + EBMS_NS + "}Messaging;";

    /** The parts of a sender that would not sign the ebMS header: the body and the attachments only. */
    private static final String SIGNATURE_PARTS_WITHOUT_EBMS_HEADER = "{}cid:Attachments;{Element}{" + SOAP_NS + "}Body;";

    private static final String EBMS_HEADER = "<eb:Messaging><eb:UserMessage><eb:MessageInfo><eb:MessageId>" + MESSAGE_ID + "</eb:MessageId></eb:MessageInfo></eb:UserMessage></eb:Messaging>";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";

    private static final String KEY_ALIAS = "blue_gw_signer";
    private static final String KEY_PASSWORD = "test123";

    private static final String MESSAGE_FRAGMENT_HEADER = "<mf:MessageFragment soap:mustUnderstand=\"true\">"
            + "<mf:GroupId>group-1</mf:GroupId><mf:FragmentCount>3</mf:FragmentCount><mf:FragmentNum>1</mf:FragmentNum>"
            + "</mf:MessageFragment>";

    private final PKIUtil pkiUtil = new PKIUtil();

    private final MessageSecurityPartsParser messageSecurityPartsParser = new MessageSecurityPartsParser();

    private final SignaturePartsValidator signaturePartsValidator = new SignaturePartsValidator(new SoapSecurityUtil());

    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator = new VerifiedSecurityPartsValidator(
            new VerifiedSecurityResultsProvider(),
            messageSecurityPartsParser,
            new MessageUtil(null, null, null, null, null, null, null, null));

    private Crypto crypto;

    private String defaultSignatureParts;

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        WSSConfig.init();
    }

    @BeforeEach
    void setUp() throws Exception {
        crypto = buildCrypto();
        Properties defaults = new Properties();
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(DEFAULT_PROPERTIES)) {
            if (inputStream == null) {
                throw new IllegalStateException("Default properties not found on classpath: " + DEFAULT_PROPERTIES);
            }
            defaults.load(inputStream);
        }
        defaultSignatureParts = defaults.getProperty(OUT_SIGNATURE_PARTS_PROPERTY);
    }

    @Test
    void messageFragmentHeaderOfAFragmentIsSignedAndTheFragmentIsAccepted() throws Exception {
        Document fragment = sign(envelope(MESSAGE_FRAGMENT_HEADER), defaultSignatureParts);

        SoapMessage received = verifyWithWss4j(fragment);

        assertTrue(isCoveredByTheVerifiedSignature(received, MESSAGE_FRAGMENT_NS, "MessageFragment"),
                "The MessageFragment header of a fragment must be covered by the signature");
        assertDoesNotThrow(() -> signaturePartsValidator.validateSignatureParts(received, fragment.getDocumentElement(), receiverConfiguration(defaultSignatureParts), false, MESSAGE_ID));
        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(received, receiverConfiguration(defaultSignatureParts), MESSAGE_ID));
    }

    /**
     * The header is signed when the message carries it: a message that is not a fragment is signed without it, and is
     * not required to have it.
     */
    @Test
    void messageThatIsNotAFragmentIsSignedAndAcceptedWithoutTheHeader() throws Exception {
        Document userMessage = sign(envelope(""), defaultSignatureParts);

        SoapMessage received = verifyWithWss4j(userMessage);

        assertTrue(isCoveredByTheVerifiedSignature(received, EBMS_NS, "Messaging"));
        assertTrue(isCoveredByTheVerifiedSignature(received, SOAP_NS, "Body"));
        assertFalse(isCoveredByTheVerifiedSignature(received, MESSAGE_FRAGMENT_NS, "MessageFragment"));
        assertDoesNotThrow(() -> signaturePartsValidator.validateSignatureParts(received, userMessage.getDocumentElement(), receiverConfiguration(defaultSignatureParts), false, MESSAGE_ID));
        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(received, receiverConfiguration(defaultSignatureParts), MESSAGE_ID));
    }

    /**
     * Unlike the MessageFragment header, the ebMS header is a part of every message, as the SOAP body is: WSS4J must
     * sign it, and refuses to sign an envelope that does not have it, so such an envelope is not sent.
     */
    @Test
    void envelopeWithoutTheEbmsHeaderIsNotSigned() throws Exception {
        Document envelopeWithoutEbmsHeader = envelopeWithHeaderBlocks("");

        assertThrows(WSSecurityException.class, () -> sign(envelopeWithoutEbmsHeader, defaultSignatureParts),
                "An outgoing envelope without its eb:Messaging header must not be signed");
    }

    /**
     * On reception, the early check of the signed parts treats the ebMS header the same way: an envelope without it
     * lacks a required part, whereas the MessageFragment header may be absent.
     */
    @Test
    void signedEnvelopeWithoutTheEbmsHeaderIsRejectedByTheEarlyCheck() throws Exception {
        Document envelopeWithoutEbmsHeader = sign(envelopeWithHeaderBlocks(""), SIGNATURE_PARTS_WITHOUT_EBMS_HEADER);

        SoapMessage received = verifyWithWss4j(envelopeWithoutEbmsHeader);

        EbMS3Exception earlyRejection = assertThrows(EbMS3Exception.class,
                () -> signaturePartsValidator.validateSignatureParts(received, envelopeWithoutEbmsHeader.getDocumentElement(), receiverConfiguration(defaultSignatureParts), false, MESSAGE_ID));
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, earlyRejection.getEbMS3ErrorCode());
        assertTrue(earlyRejection.getMessage().contains("Required signature part not found in SOAP envelope: {" + EBMS_NS + "}Messaging"),
                "Unexpected rejection reason: " + earlyRejection.getMessage());
    }

    @Test
    void changedFragmentNumberBreaksTheSignature() throws Exception {
        Document fragment = sign(envelope(MESSAGE_FRAGMENT_HEADER), defaultSignatureParts);
        fragment.getElementsByTagNameNS(MESSAGE_FRAGMENT_NS, "FragmentNum").item(0).setTextContent("2");

        assertThrows(WSSecurityException.class, () -> verifyWithWss4j(fragment),
                "A change to the signed MessageFragment header must break the signature");
    }

    /**
     * Domibus 5.2.0 to 5.2.2 do not sign the header: their fragments are rejected by a receiver that requires it, which
     * is the default.
     */
    @Test
    void fragmentWhoseMessageFragmentHeaderIsNotSignedIsRejected() throws Exception {
        Document fragment = sign(envelope(MESSAGE_FRAGMENT_HEADER), SIGNATURE_PARTS_WITHOUT_MESSAGE_FRAGMENT);

        SoapMessage received = verifyWithWss4j(fragment);

        assertFalse(isCoveredByTheVerifiedSignature(received, MESSAGE_FRAGMENT_NS, "MessageFragment"));
        assertRejected(received, "Required signature part not signed: {" + MESSAGE_FRAGMENT_NS + "}MessageFragment");
        EbMS3Exception earlyRejection = assertThrows(EbMS3Exception.class,
                () -> signaturePartsValidator.validateSignatureParts(received, fragment.getDocumentElement(), receiverConfiguration(defaultSignatureParts), false, MESSAGE_ID));
        assertTrue(earlyRejection.getMessage().contains("MessageFragment"), "Unexpected rejection reason: " + earlyRejection.getMessage());
    }

    /**
     * A receiver that must accept the fragments of such senders until they are upgraded removes the header from the
     * parts it requires.
     */
    @Test
    void fragmentWhoseHeaderIsNotSignedIsAcceptedByAReceiverThatDoesNotRequireIt() throws Exception {
        Document fragment = sign(envelope(MESSAGE_FRAGMENT_HEADER), SIGNATURE_PARTS_WITHOUT_MESSAGE_FRAGMENT);

        SoapMessage received = verifyWithWss4j(fragment);

        assertDoesNotThrow(() -> verifiedSecurityPartsValidator.validateVerifiedParts(received, receiverConfiguration(SIGNATURE_PARTS_WITHOUT_MESSAGE_FRAGMENT), MESSAGE_ID));
    }

    /**
     * The signed header is moved into another element: the signature still verifies, but the message no longer has a
     * MessageFragment header and would be processed as an ordinary user message.
     */
    @Test
    void signedMessageFragmentHeaderMovedOutOfTheSoapHeaderIsRejected() throws Exception {
        Document fragment = sign(envelope(MESSAGE_FRAGMENT_HEADER), defaultSignatureParts);
        moveMessageFragmentIntoAWrapper(fragment);

        SoapMessage received = verifyWithWss4j(fragment);

        assertRejected(received, "Required signature part is not a SOAP header block: {" + MESSAGE_FRAGMENT_NS + "}MessageFragment");
    }

    /**
     * The signed header is not a SOAP header block, and another header with another fragment number takes its place.
     */
    @Test
    void forgedMessageFragmentHeaderInThePlaceOfTheSignedOneIsRejected() throws Exception {
        Document fragment = sign(envelope(MESSAGE_FRAGMENT_HEADER), defaultSignatureParts);
        Element original = messageFragmentOf(fragment);
        Element forged = (Element) original.cloneNode(true);
        forged.removeAttributeNS(WSConstants.WSU_NS, "Id");
        forged.getElementsByTagNameNS(MESSAGE_FRAGMENT_NS, "FragmentNum").item(0).setTextContent("2");
        Element header = (Element) original.getParentNode();
        moveMessageFragmentIntoAWrapper(fragment);
        header.insertBefore(forged, header.getFirstChild());

        SoapMessage received = verifyWithWss4j(fragment);

        assertRejected(received, "{" + MESSAGE_FRAGMENT_NS + "}MessageFragment");
    }

    // --- assertions --------------------------------------------------------------------------------------------------

    private void assertRejected(SoapMessage received, String expectedMessage) {
        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> verifiedSecurityPartsValidator.validateVerifiedParts(received, receiverConfiguration(defaultSignatureParts), MESSAGE_ID));
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, exception.getEbMS3ErrorCode());
        assertTrue(exception.getMessage().contains(expectedMessage), "Unexpected rejection reason: " + exception.getMessage());
    }

    private boolean isCoveredByTheVerifiedSignature(SoapMessage received, String namespace, String localName) {
        @SuppressWarnings("unchecked")
        List<WSHandlerResult> handlerResults = (List<WSHandlerResult>) received.get(WSHandlerConstants.RECV_RESULTS);
        for (WSSecurityEngineResult signatureResult : handlerResults.get(0).getActionResults().get(WSConstants.SIGN)) {
            @SuppressWarnings("unchecked")
            List<WSDataRef> signedReferences = (List<WSDataRef>) signatureResult.get(WSSecurityEngineResult.TAG_DATA_REF_URIS);
            for (WSDataRef signedReference : signedReferences) {
                Element protectedElement = signedReference.getProtectedElement();
                if (protectedElement != null && localName.equals(protectedElement.getLocalName()) && namespace.equals(protectedElement.getNamespaceURI())) {
                    return true;
                }
            }
        }
        return false;
    }

    // --- message building --------------------------------------------------------------------------------------------

    /**
     * Builds the envelope by parsing XML, as a received message is: its namespace declarations are then real attributes,
     * so the signature made on it still verifies once the envelope has been copied into a SAAJ message.
     */
    private Document envelope(String messageFragmentHeader) throws Exception {
        return envelopeWithHeaderBlocks(EBMS_HEADER + messageFragmentHeader);
    }

    private Document envelopeWithHeaderBlocks(String headerBlocks) throws Exception {
        String envelopeXml = "<soap:Envelope xmlns:soap=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\" xmlns:mf=\"" + MESSAGE_FRAGMENT_NS + "\">"
                + "<soap:Header>"
                + headerBlocks
                + "</soap:Header>"
                + "<soap:Body/>"
                + "</soap:Envelope>";
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(envelopeXml.getBytes(StandardCharsets.UTF_8)));
    }

    private Element messageFragmentOf(Document document) {
        return (Element) document.getElementsByTagNameNS(MESSAGE_FRAGMENT_NS, "MessageFragment").item(0);
    }

    private void moveMessageFragmentIntoAWrapper(Document document) {
        Element messageFragment = messageFragmentOf(document);
        Element header = (Element) messageFragment.getParentNode();
        Element wrapper = document.createElementNS(WRAPPER_NS, "moved:Wrapper");
        header.appendChild(wrapper);
        wrapper.appendChild(messageFragment);
    }

    // --- signing, the way Domibus configures WSS4J for an outgoing message -----------------------------------------------

    /**
     * Signs the envelope with WSS4J, given the configuration Domibus builds for an outgoing message of a security
     * profile that signs the given parts.
     */
    private Document sign(Document document, String signedParts) throws Exception {
        MultiDomainCryptoService multiDomainCryptoService = mock(MultiDomainCryptoService.class);
        when(multiDomainCryptoService.getCrypto(any())).thenReturn(crypto);
        SimpleKeystorePasswordCallback keystorePasswordCallback = mock(SimpleKeystorePasswordCallback.class);
        doAnswer(invocation -> {
            Callback[] callbacks = invocation.getArgument(0);
            ((WSPasswordCallback) callbacks[0]).setPassword(KEY_PASSWORD);
            return null;
        }).when(keystorePasswordCallback).handle(any());
        SecurityProfileHelper securityProfileHelper = new SecurityProfileHelper(keystorePasswordCallback, multiDomainCryptoService, null, null, messageSecurityPartsParser);

        SecurityProfileConfiguration senderConfiguration = new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signaturePrivateKeyAlias(KEY_ALIAS)
                .signatureOutKeyIdentifier("DirectReference")
                .signatureOutSignatureAlgorithm(RSA_SHA256)
                .signatureOutDigestAlgorithm(SHA256)
                .signatureOutSignedParts(signedParts);
        Map<String, Object> outgoingConfiguration = securityProfileHelper.getOutgoingSecurityConfigurationAsMap(senderConfiguration, false);

        RequestData requestData = new RequestData();
        requestData.setWssConfig(WSSConfig.getNewInstance());
        requestData.setMsgContext(outgoingConfiguration);
        requestData.setUsername(KEY_ALIAS);
        // the attachments are among the signed parts: WSS4J asks for them, and the messages of this test have none
        requestData.setAttachmentCallbackHandler(callbacks -> {
            for (Callback callback : callbacks) {
                if (callback instanceof AttachmentRequestCallback) {
                    ((AttachmentRequestCallback) callback).setAttachments(Collections.emptyList());
                }
            }
        });
        new SigningHandler().sign(document, requestData);
        return document;
    }

    /**
     * Runs the signature action of WSS4J on a configuration held in a map, as the CXF outgoing interceptor does on the
     * properties of the message.
     */
    private static class SigningHandler extends WSHandler {

        void sign(Document document, RequestData requestData) throws WSSecurityException {
            HandlerAction signatureAction = new HandlerAction(WSConstants.SIGN);
            doSenderAction(document, requestData, Collections.singletonList(signatureAction), true);
        }

        @Override
        public Object getOption(String key) {
            return null;
        }

        @SuppressWarnings("unchecked")
        @Override
        public Object getProperty(Object msgContext, String key) {
            return ((Map<String, Object>) msgContext).get(key);
        }

        @SuppressWarnings("unchecked")
        @Override
        public void setProperty(Object msgContext, String key, Object value) {
            ((Map<String, Object>) msgContext).put(key, value);
        }

        @Override
        public String getPassword(Object msgContext) {
            return null;
        }

        @Override
        public void setPassword(Object msgContext, String password) {
            // the password comes from the callback handler of the configuration
        }
    }

    // --- verification, the way a message is received -----------------------------------------------------------------

    /**
     * Receives the envelope the way CXF does: it becomes a SAAJ message, WSS4J verifies the DOM behind that message,
     * and its results are published on the CXF message.
     */
    private SoapMessage verifyWithWss4j(Document document) throws Exception {
        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        Element soapEnvelope = (Element) DOMUtils.getDomElement(soapMessage.getSOAPPart().getEnvelope());

        WSSecurityEngine engine = new WSSecurityEngine();
        RequestData requestData = new RequestData();
        requestData.setWssConfig(WSSConfig.getNewInstance());
        requestData.setSigVerCrypto(crypto);
        WSHandlerResult handlerResult = engine.processSecurityHeader(soapEnvelope.getOwnerDocument(), requestData);

        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setContent(SOAPMessage.class, soapMessage);
        message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
        return message;
    }

    /**
     * The configuration of a receiver that requires the given parts to be signed, parsed as Domibus parses the property.
     */
    private SecurityProfileConfiguration receiverConfiguration(String requiredSignedParts) {
        MessageSecurityParts signatureParts = messageSecurityPartsParser.parseMessageParts(requiredSignedParts);
        return new SecurityProfileConfiguration()
                .signatureEnabled(true)
                .signatureInSignedPartsRawValue(requiredSignedParts)
                .signatureInSignedParts(signatureParts);
    }

    // --- crypto ------------------------------------------------------------------------------------------------------

    private Crypto buildCrypto() throws Exception {
        Date notBefore = new Date(System.currentTimeMillis() - 86_400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 86_400_000L);
        KeyPair keyPair = PKIUtil.generateKeyPair();
        X509Certificate certificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(42), "CN=" + KEY_ALIAS, notBefore, notAfter, keyPair);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(KEY_ALIAS, keyPair.getPrivate(), KEY_PASSWORD.toCharArray(), new Certificate[]{certificate});

        Merlin merlin = new Merlin();
        merlin.setKeyStore(keyStore);
        merlin.setTrustStore(keyStore);
        return merlin;
    }
}
