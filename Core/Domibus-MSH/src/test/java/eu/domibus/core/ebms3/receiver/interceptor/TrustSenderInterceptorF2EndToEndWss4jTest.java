package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.certificate.CertificateExchangeType;
import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.test.common.PKIUtil;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.engine.WSSecurityEngine;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.apache.wss4j.dom.message.WSSecSignature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression test for security finding F2, driving the real WSS4J library (the version Domibus ships) for signing and
 * verification, plus Domibus's real {@link TrustSenderInterceptor} and {@link VerifiedSecurityResultsProvider}.
 * <p>
 * The sender certificate is the one WSS4J verified the signature with. The tests verify, with WSS4J, envelopes that
 * carry a second security token, hand WSS4J's results to
 * {@code TrustSenderInterceptor.validateVerifiedSenderCertificate}, and show that the certificate validated and
 * published for the authorization is the one that signed. They also show that a revoked signing certificate is
 * rejected, and that a message with two verified signatures is rejected, since the sender would be ambiguous.
 * <p>
 * The sender certificate must be found however the signature references it, so the test also signs with each key
 * identifier Domibus can be configured with ({@code domibus.security.profile.*.out.signature.keyIdentifier} and
 * {@code .pkipath}): DirectReference, DirectReference with PKIPath, IssuerSerial and SKIKeyIdentifier.
 * <p>
 * Only the CRL/OCSP outcome is simulated ({@code CertificateService.isCertificateChainValid}).
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class TrustSenderInterceptorF2EndToEndWss4jTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String WSSE_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String FOREIGN_NS = "urn:foo";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";
    private static final String C14N_EXCLUSIVE = "http://www.w3.org/2001/10/xml-exc-c14n#";
    private static final String VALUE_TYPE_X509V3 = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#X509v3";
    private static final String ENCODING_TYPE = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary";

    private static final String ATTACKER_C_ALIAS = "attacker_c";
    private static final String PARTY_A_ALIAS = "party_a";
    private static final String KEY_PASSWORD = "test123";
    private static final BigInteger SERIAL_C = BigInteger.valueOf(3003);
    private static final BigInteger SERIAL_A = BigInteger.valueOf(4004);
    private static final BigInteger SERIAL_CA = BigInteger.valueOf(9001);

    private static final String MESSAGE_ID = "message-id";
    private static final String PUBLISHED_CHAIN = "published-certificate-chain";

    private final PKIUtil pkiUtil = new PKIUtil();

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected Wss4JMultiDomainCryptoProvider crypto;

    @Mock
    private CertificateService certificateService;

    @Spy
    private VerifiedSecurityResultsProvider verifiedSecurityResultsProvider = new VerifiedSecurityResultsProvider();

    @InjectMocks
    private TrustSenderInterceptor trustSenderInterceptor;

    private X509Certificate certificateC;

    private X509Certificate certificateA;

    /** Serial number of the certificate the simulated CRL lists as revoked; none by default. */
    private BigInteger revokedSerial;

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        WSSConfig.init();
    }

    @BeforeEach
    void senderCertificateValidationEnabled() throws Exception {
        revokedSerial = null;
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(true);
        when(certificateService.extractLeafCertificateFromChain(any()))
                .thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).get(0));
        when(crypto.getX509Identifier(any())).thenReturn("alias");
        when(certificateService.serializeCertificateChainIntoPemFormat(any())).thenReturn(PUBLISHED_CHAIN);
        // Simulated CRL/OCSP: a chain is valid unless its signing certificate is the revoked one.
        when(certificateService.isCertificateChainValid(any())).thenAnswer(invocation -> {
            List<?> certificateChain = invocation.getArgument(0);
            X509Certificate signingCertificate = (X509Certificate) certificateChain.get(0);
            return !signingCertificate.getSerialNumber().equals(revokedSerial);
        });
    }

    /**
     * Variant 1 of the second security token.
     */
    @Test
    void decoyWithSameWsuIdInDifferentCase_isIgnored() throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto);
        Element securityHeader = securityHeaderOf(signed);
        String realTokenId = firstBinarySecurityTokenId(securityHeader);
        prependDecoyToken(securityHeader, certificateA, WSU_NS, "wsu:Id", realTokenId.toUpperCase());

        SoapMessage message = verifyWithWss4j(signed, wss4jCrypto);
        trustSenderInterceptor.validateVerifiedSenderCertificate(message, PARTY_A_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
    }

    /**
     * Variant 2 of the second security token.
     */
    @Test
    void decoyWithIdAttributeInAnotherNamespace_isIgnored() throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto);
        Element securityHeader = securityHeaderOf(signed);
        String realTokenId = firstBinarySecurityTokenId(securityHeader);
        prependDecoyToken(securityHeader, certificateA, FOREIGN_NS, "foo:Id", realTokenId);

        SoapMessage message = verifyWithWss4j(signed, wss4jCrypto);
        trustSenderInterceptor.validateVerifiedSenderCertificate(message, PARTY_A_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
    }

    /**
     * Variant 3 of the second security token.
     */
    @Test
    void decoyWithUnqualifiedLowercaseId_isIgnored() throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto);
        Element securityHeader = securityHeaderOf(signed);
        String realTokenId = firstBinarySecurityTokenId(securityHeader);
        prependDecoyToken(securityHeader, certificateA, null, "id", realTokenId);

        SoapMessage message = verifyWithWss4j(signed, wss4jCrypto);
        trustSenderInterceptor.validateVerifiedSenderCertificate(message, PARTY_A_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
    }

    /**
     * Control: with a single token the sender certificate is the signing certificate.
     */
    @Test
    void control_withoutDecoy_theSigningCertificateIsTheSenderCertificate() throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto);

        SoapMessage message = verifyWithWss4j(signed, wss4jCrypto);
        trustSenderInterceptor.validateVerifiedSenderCertificate(message, ATTACKER_C_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
    }

    /**
     * The revocation check runs on the certificate that signed: a revoked signing certificate is rejected whatever other
     * token the message carries.
     */
    @Test
    void revokedSignerIsRejectedAlthoughTheDecoyCertificateIsNotRevoked() throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto);
        Element securityHeader = securityHeaderOf(signed);
        String realTokenId = firstBinarySecurityTokenId(securityHeader);
        prependDecoyToken(securityHeader, certificateA, WSU_NS, "wsu:Id", realTokenId.toUpperCase());
        revokedSerial = SERIAL_C;

        SoapMessage message = verifyWithWss4j(signed, wss4jCrypto);
        Fault fault = assertThrows(Fault.class,
                () -> trustSenderInterceptor.validateVerifiedSenderCertificate(message, ATTACKER_C_ALIAS, false, MESSAGE_ID),
                "F2 revocation bypass: a revoked signer must be rejected whatever other token the message carries");

        assertFailedAuthentication(fault);
    }

    /**
     * Two verified signatures: C signs the header and the body, A's key signs the body again. Either certificate could
     * pass for the sender's, so the message is rejected.
     */
    @Test
    void messageWithTwoVerifiedSignaturesIsRejected() throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto);
        addSignature(signed, wss4jCrypto, PARTY_A_ALIAS, Collections.singletonList(new WSEncryptionPart("Body", SOAP_NS, "Element")));

        SoapMessage message = verifyWithWss4j(signed, wss4jCrypto);
        Fault fault = assertThrows(Fault.class,
                () -> trustSenderInterceptor.validateVerifiedSenderCertificate(message, PARTY_A_ALIAS, false, MESSAGE_ID),
                "A message with more than one verified signature does not identify one sender");

        assertFailedAuthentication(fault);
    }

    /**
     * DirectReference: the certificate travels in the message as a binary security token.
     */
    @Test
    void directReference_theTokenCertificateIsTheSenderCertificate() throws Exception {
        SoapMessage message = signedByCAndVerified(WSConstants.BST_DIRECT_REFERENCE, true);

        trustSenderInterceptor.validateVerifiedSenderCertificate(message, ATTACKER_C_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
        assertEquals(List.of(SERIAL_C), serialsOf(publishedChain()), "Only the signing certificate is in the token");
        assertEquals(CertificateExchangeType.BINARY_SECURITY_TOKEN.name(), message.get(CertificateExchangeType.getKey()));
    }

    /**
     * DirectReference with PKIPath: the token carries the signing certificate and its issuers, and the whole chain is
     * validated and published.
     */
    @Test
    void pkiPath_theWholeTokenChainIsValidatedAndPublished() throws Exception {
        SoapMessage message = signedByCAndVerified(WSConstants.BST_DIRECT_REFERENCE, false);

        trustSenderInterceptor.validateVerifiedSenderCertificate(message, ATTACKER_C_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
        assertEquals(List.of(SERIAL_C, SERIAL_CA), serialsOf(publishedChain()), "The PKIPath token carries the signing certificate and its issuer");
        assertEquals(CertificateExchangeType.BINARY_SECURITY_TOKEN.name(), message.get(CertificateExchangeType.getKey()));
    }

    /**
     * IssuerSerial: the message only names the certificate; WSS4J resolves it from the truststore.
     */
    @Test
    void issuerSerial_theCertificateWss4jResolvedIsTheSenderCertificate() throws Exception {
        SoapMessage message = signedByCAndVerified(WSConstants.ISSUER_SERIAL, true);

        trustSenderInterceptor.validateVerifiedSenderCertificate(message, ATTACKER_C_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
        assertEquals(CertificateExchangeType.KEY_INFO.name(), message.get(CertificateExchangeType.getKey()));
    }

    /**
     * SKIKeyIdentifier: the message only carries the subject key identifier; WSS4J resolves the certificate from the
     * truststore.
     */
    @Test
    void subjectKeyIdentifier_theCertificateWss4jResolvedIsTheSenderCertificate() throws Exception {
        SoapMessage message = signedByCAndVerified(WSConstants.SKI_KEY_IDENTIFIER, true);

        trustSenderInterceptor.validateVerifiedSenderCertificate(message, ATTACKER_C_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
        assertEquals(CertificateExchangeType.KEY_INFO.name(), message.get(CertificateExchangeType.getKey()));
    }

    /**
     * A token the signature does not reference is ignored whatever the reference type: here the signature uses
     * IssuerSerial.
     */
    @Test
    void issuerSerialWithADecoyToken_theDecoyIsIgnored() throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto, WSConstants.ISSUER_SERIAL, true);
        prependDecoyToken(securityHeaderOf(signed), certificateA, WSU_NS, "wsu:Id", "X509-decoy");

        SoapMessage message = verifyWithWss4j(signed, wss4jCrypto);
        trustSenderInterceptor.validateVerifiedSenderCertificate(message, PARTY_A_ALIAS, false, MESSAGE_ID);

        assertSenderCertificateIs(SERIAL_C, message);
    }

    // --- assertions --------------------------------------------------------------------------------------------------

    /**
     * Asserts that the certificate validated (trust and revocation) and the certificate published on the message for
     * the authorization are both the one with the given serial number.
     */
    @SuppressWarnings("unchecked")
    private void assertSenderCertificateIs(BigInteger expectedSerial, SoapMessage message) {
        ArgumentCaptor<List<? extends Certificate>> validatedChain = ArgumentCaptor.forClass(List.class);
        verify(certificateService, atLeastOnce()).isCertificateChainValid(validatedChain.capture());
        assertEquals(expectedSerial, signingSerialOf(validatedChain.getValue()),
                "F2: trust and revocation must be checked on the certificate WSS4J verified the signature with");

        ArgumentCaptor<List<? extends Certificate>> publishedChain = ArgumentCaptor.forClass(List.class);
        verify(certificateService).serializeCertificateChainIntoPemFormat(publishedChain.capture());
        assertEquals(expectedSerial, signingSerialOf(publishedChain.getValue()),
                "F2: the certificate published for the authorization must be the one WSS4J verified the signature with");
        assertEquals(PUBLISHED_CHAIN, message.get(CertificateExchangeType.getValue()));
    }

    private BigInteger signingSerialOf(List<? extends Certificate> certificateChain) {
        return ((X509Certificate) certificateChain.get(0)).getSerialNumber();
    }

    @SuppressWarnings("unchecked")
    private List<? extends Certificate> publishedChain() {
        ArgumentCaptor<List<? extends Certificate>> publishedChain = ArgumentCaptor.forClass(List.class);
        verify(certificateService).serializeCertificateChainIntoPemFormat(publishedChain.capture());
        return publishedChain.getValue();
    }

    private List<BigInteger> serialsOf(List<? extends Certificate> certificateChain) {
        List<BigInteger> serials = new ArrayList<>();
        for (Certificate certificate : certificateChain) {
            serials.add(((X509Certificate) certificate).getSerialNumber());
        }
        return serials;
    }

    private void assertFailedAuthentication(Fault fault) {
        EbMS3Exception ebMS3Exception = assertInstanceOf(EbMS3Exception.class, fault.getCause());
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0101, ebMS3Exception.getEbMS3ErrorCode());
    }

    // --- signing -----------------------------------------------------------------------------------------------------

    /**
     * Signs an envelope as partner C with the given key identifier, verifies it with WSS4J and returns the CXF message
     * carrying WSS4J's results.
     *
     * @param keyIdentifierType    how the signature references the certificate (a {@code WSConstants} key identifier)
     * @param useSingleCertificate for a direct reference: {@code true} for a token with the signing certificate only,
     *                             {@code false} for a PKIPath token with the whole chain
     */
    private SoapMessage signedByCAndVerified(int keyIdentifierType, boolean useSingleCertificate) throws Exception {
        Crypto wss4jCrypto = buildCrypto();
        Document signed = buildDocumentSignedByC(wss4jCrypto, keyIdentifierType, useSingleCertificate);
        return verifyWithWss4j(signed, wss4jCrypto);
    }

    /**
     * Builds an AS4-like envelope whose {@code eb:Messaging} header and body are signed by partner C, referencing its
     * certificate in a {@code wsse:BinarySecurityToken} (DirectReference, single certificate).
     */
    private Document buildDocumentSignedByC(Crypto wss4jCrypto) throws Exception {
        return buildDocumentSignedByC(wss4jCrypto, WSConstants.BST_DIRECT_REFERENCE, true);
    }

    private Document buildDocumentSignedByC(Crypto wss4jCrypto, int keyIdentifierType, boolean useSingleCertificate) throws Exception {
        Document document = newDocument();
        Element envelope = document.createElementNS(SOAP_NS, "soap:Envelope");
        document.appendChild(envelope);
        Element header = document.createElementNS(SOAP_NS, "soap:Header");
        envelope.appendChild(header);

        Element messaging = document.createElementNS(EBMS_NS, "eb:Messaging");
        setWsuId(messaging, "messaging-id");
        messaging.appendChild(document.createElementNS(EBMS_NS, "eb:UserMessage"));
        header.appendChild(messaging);

        Element body = document.createElementNS(SOAP_NS, "soap:Body");
        setWsuId(body, "body-id");
        body.appendChild(document.createElementNS(EBMS_NS, "eb:Payload"));
        envelope.appendChild(body);

        List<WSEncryptionPart> signedParts = List.of(
                new WSEncryptionPart("Messaging", EBMS_NS, "Element"),
                new WSEncryptionPart("Body", SOAP_NS, "Element"));
        addSignature(document, wss4jCrypto, ATTACKER_C_ALIAS, signedParts, keyIdentifierType, useSingleCertificate);
        return document;
    }

    private void addSignature(Document document, Crypto wss4jCrypto, String signerAlias, List<WSEncryptionPart> signedParts) throws Exception {
        addSignature(document, wss4jCrypto, signerAlias, signedParts, WSConstants.BST_DIRECT_REFERENCE, true);
    }

    private void addSignature(Document document, Crypto wss4jCrypto, String signerAlias, List<WSEncryptionPart> signedParts,
                              int keyIdentifierType, boolean useSingleCertificate) throws Exception {
        WSSecHeader secHeader = new WSSecHeader(document);
        secHeader.insertSecurityHeader();

        WSSecSignature signature = new WSSecSignature(secHeader);
        signature.setUserInfo(signerAlias, KEY_PASSWORD);
        signature.setKeyIdentifierType(keyIdentifierType);
        signature.setUseSingleCertificate(useSingleCertificate);
        signature.setSignatureAlgorithm(RSA_SHA256);
        signature.setDigestAlgo(SHA256);
        signature.setSigCanonicalization(C14N_EXCLUSIVE);
        signature.getParts().addAll(signedParts);
        signature.build(wss4jCrypto);
    }

    // --- second security token -------------------------------------------------------------------------------------------

    /**
     * Prepends a second {@code wsse:BinarySecurityToken} with the given certificate. Its id attribute is given by
     * namespace, qualified name and value.
     */
    private void prependDecoyToken(Element securityHeader, X509Certificate certificate, String idNamespace, String idQualifiedName, String idValue) throws Exception {
        Element decoy = securityHeader.getOwnerDocument().createElementNS(WSSE_NS, "wsse:BinarySecurityToken");
        decoy.setAttribute("EncodingType", ENCODING_TYPE);
        decoy.setAttribute("ValueType", VALUE_TYPE_X509V3);
        decoy.setAttributeNS(idNamespace, idQualifiedName, idValue);
        decoy.setTextContent(Base64.getEncoder().encodeToString(certificate.getEncoded()));
        securityHeader.insertBefore(decoy, securityHeader.getFirstChild());
    }

    // --- verification ------------------------------------------------------------------------------------------------

    /**
     * Verifies the envelope with WSS4J and returns a CXF message carrying WSS4J's results the way
     * {@code WSS4JInInterceptor} publishes them.
     */
    private SoapMessage verifyWithWss4j(Document document, Crypto wss4jCrypto) throws Exception {
        WSSecurityEngine engine = new WSSecurityEngine();
        RequestData requestData = new RequestData();
        requestData.setWssConfig(WSSConfig.getNewInstance());
        requestData.setSigVerCrypto(wss4jCrypto);
        WSHandlerResult handlerResult = engine.processSecurityHeader(document, requestData);

        SoapMessage message = new SoapMessage(new MessageImpl());
        message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
        return message;
    }

    private Element securityHeaderOf(Document document) {
        return (Element) document.getElementsByTagNameNS(WSSE_NS, "Security").item(0);
    }

    private String firstBinarySecurityTokenId(Element securityHeader) {
        Element binarySecurityToken = (Element) securityHeader.getElementsByTagNameNS(WSSE_NS, "BinarySecurityToken").item(0);
        return binarySecurityToken.getAttributeNS(WSU_NS, "Id");
    }

    // --- crypto / helpers --------------------------------------------------------------------------------------------

    /**
     * The receiver's view: both partners are trusted. The keystore holds both private keys so the test can sign as
     * either. Partner C's certificate is issued by a test CA, so that a PKIPath token has a chain to carry.
     */
    private Crypto buildCrypto() throws Exception {
        Date notBefore = new Date(System.currentTimeMillis() - 86_400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 86_400_000L);

        KeyPair keyPairCa = PKIUtil.generateKeyPair();
        X509Certificate certificateCa = pkiUtil.generateCertificate("CN=test_ca", SERIAL_CA, notBefore, notAfter, null, null,
                null, null, null, PKIUtil.SIGNATURE_ALGORITHM, null, true, keyPairCa);
        KeyPair keyPairC = PKIUtil.generateKeyPair();
        certificateC = pkiUtil.generateCertificate("CN=" + ATTACKER_C_ALIAS, SERIAL_C, notBefore, notAfter, certificateCa, keyPairCa.getPrivate(),
                null, null, null, PKIUtil.SIGNATURE_ALGORITHM, null, false, keyPairC);
        KeyPair keyPairA = PKIUtil.generateKeyPair();
        certificateA = pkiUtil.createCertificateWithSubject(SERIAL_A, "CN=" + PARTY_A_ALIAS, notBefore, notAfter, keyPairA);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(ATTACKER_C_ALIAS, keyPairC.getPrivate(), KEY_PASSWORD.toCharArray(), new Certificate[]{certificateC, certificateCa});
        keyStore.setKeyEntry(PARTY_A_ALIAS, keyPairA.getPrivate(), KEY_PASSWORD.toCharArray(), new Certificate[]{certificateA});

        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);
        trustStore.setCertificateEntry("test_ca", certificateCa);
        trustStore.setCertificateEntry(ATTACKER_C_ALIAS, certificateC);
        trustStore.setCertificateEntry(PARTY_A_ALIAS, certificateA);

        Merlin merlin = new Merlin();
        merlin.setKeyStore(keyStore);
        merlin.setTrustStore(trustStore);
        return merlin;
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
