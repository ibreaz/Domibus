package eu.domibus.core.ebms3;

import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.api.security.SecurityTokenReferenceEnum;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.util.DomibusDomUtil;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests that the metadata used to choose the security profile of an incoming message is read from the elements that
 * WSS4J processes in the {@code wsse:Security} header: the {@code ds:Signature} and the {@code xenc:EncryptedKey}, and
 * their children, each in the namespace its specification defines.
 * <p>
 * WSS4J skips an element of the security header that it does not know. An element with the local name of a signature
 * or of an encrypted key, but in another namespace or in another letter case, must therefore not be the one the
 * security profile is derived from.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class SoapElementsExtractorUtilImplTest {

    private static final String RSA_ENVELOPE = "dataset/as4/binarySecurityToken_incoming_message.xml";

    private static final String WSSE_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";
    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String XENC_NS = "http://www.w3.org/2001/04/xmlenc#";
    private static final String OTHER_NAMESPACE = "urn:other-namespace";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
    private static final String RSA_OAEP = "http://www.w3.org/2009/xmlenc11#rsa-oaep";
    private static final String MGF1_SHA256 = "http://www.w3.org/2009/xmlenc11#mgf1sha256";
    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";
    private static final String OTHER_ALGORITHM = "urn:other-algorithm";
    private static final String SUBJECT_KEY_IDENTIFIER_VALUE_TYPE = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#X509SubjectKeyIdentifier";

    private final SoapElementsExtractorUtilImpl soapElementsExtractorUtil =
            new SoapElementsExtractorUtilImpl(Mockito.mock(XMLUtil.class), new DomibusDomUtil(), Mockito.mock(SoapUtil.class));

    @ParameterizedTest
    @CsvSource({
            "dataset/as4/binarySecurityToken_incoming_message.xml, BINARY_SECURITY_TOKEN",
            "dataset/as4/ski_incoming_message.xml, SUBJECT_KEY_IDENTIFIER",
            "dataset/as4/issuerSerial_incoming_message.xml, ISSUER_SERIAL",
            "dataset/as4/bst_X509PKIPathv1_incoming_message.xml, PKI_PATH"
    })
    void metadataOfAnRsaMessage(String envelopeResource, SecurityTokenReferenceEnum expectedCertificateReferenceType) throws Exception {
        SecurityProfileMetadata metadata = soapElementsExtractorUtil.extractSecurityProfileMetadata(securityHeader(loadEnvelope(envelopeResource)));

        assertRsaMetadata(metadata);
        assertEquals(expectedCertificateReferenceType, metadata.getSignatureCertificateReferenceType());
    }

    @Test
    void metadataOfAnX25519Message() throws Exception {
        SecurityProfileMetadata metadata = soapElementsExtractorUtil.extractSecurityProfileMetadata(securityHeader(loadEnvelope("dataset/as4/x25519.xml")));

        assertEquals("http://www.w3.org/2021/04/xmldsig-more#eddsa-ed25519", metadata.getSignatureAlgorithm());
        assertEquals("http://www.w3.org/2001/04/xmlenc#kw-aes128", metadata.getEncryptionKeyTransportAlgorithm());
        assertNull(metadata.getEncryptionMGFAlgorithm());
        assertNull(metadata.getEncryptionDigestAlgorithm());
        assertEquals("http://www.w3.org/2021/04/xmldsig-more#x25519", metadata.getEncryptionKeyAgreementMethod());
        assertEquals("http://www.w3.org/2021/04/xmldsig-more#hkdf", metadata.getEncryptionKeyDerivationFunction());
        assertEquals(SecurityTokenReferenceEnum.BINARY_SECURITY_TOKEN, metadata.getSignatureCertificateReferenceType());
    }

    @Test
    void signatureElementOfAnotherNamespace_placedFirst_isIgnored() throws Exception {
        Element securityHeader = securityHeader(loadEnvelope(RSA_ENVELOPE));
        Element otherSignature = prepend(securityHeader, OTHER_NAMESPACE, "other:Signature");
        Element signedInfo = prepend(otherSignature, DS_NS, "ds:SignedInfo");
        prepend(signedInfo, DS_NS, "ds:SignatureMethod").setAttribute("Algorithm", OTHER_ALGORITHM);

        SecurityProfileMetadata metadata = soapElementsExtractorUtil.extractSecurityProfileMetadata(securityHeader);

        assertRsaMetadata(metadata);
        assertEquals(SecurityTokenReferenceEnum.BINARY_SECURITY_TOKEN, metadata.getSignatureCertificateReferenceType());
    }

    @Test
    void signatureElementInAnotherLetterCase_placedFirst_isIgnored() throws Exception {
        Element securityHeader = securityHeader(loadEnvelope(RSA_ENVELOPE));
        Element otherSignature = prepend(securityHeader, DS_NS, "ds:signature");
        Element signedInfo = prepend(otherSignature, DS_NS, "ds:SignedInfo");
        prepend(signedInfo, DS_NS, "ds:SignatureMethod").setAttribute("Algorithm", OTHER_ALGORITHM);

        SecurityProfileMetadata metadata = soapElementsExtractorUtil.extractSecurityProfileMetadata(securityHeader);

        assertRsaMetadata(metadata);
    }

    @Test
    void encryptedKeyElementOfAnotherNamespace_placedFirst_isIgnored() throws Exception {
        Element securityHeader = securityHeader(loadEnvelope(RSA_ENVELOPE));
        Element otherEncryptedKey = prepend(securityHeader, OTHER_NAMESPACE, "other:EncryptedKey");
        prepend(otherEncryptedKey, XENC_NS, "xenc:EncryptionMethod").setAttribute("Algorithm", OTHER_ALGORITHM);

        SecurityProfileMetadata metadata = soapElementsExtractorUtil.extractSecurityProfileMetadata(securityHeader);

        assertRsaMetadata(metadata);
    }

    @Test
    void encryptionMethodElementOfAnotherNamespace_placedFirstInTheEncryptedKey_isIgnored() throws Exception {
        Element securityHeader = securityHeader(loadEnvelope(RSA_ENVELOPE));
        Element encryptedKey = (Element) securityHeader.getElementsByTagNameNS(XENC_NS, "EncryptedKey").item(0);
        prepend(encryptedKey, OTHER_NAMESPACE, "other:EncryptionMethod").setAttribute("Algorithm", OTHER_ALGORITHM);

        SecurityProfileMetadata metadata = soapElementsExtractorUtil.extractSecurityProfileMetadata(securityHeader);

        assertRsaMetadata(metadata);
    }

    @Test
    void securityTokenReferenceElementOfAnotherNamespace_placedFirstInTheKeyInfoOfTheSignature_isIgnored() throws Exception {
        Element securityHeader = securityHeader(loadEnvelope(RSA_ENVELOPE));
        Element signature = (Element) securityHeader.getElementsByTagNameNS(DS_NS, "Signature").item(0);
        Element keyInfo = (Element) signature.getElementsByTagNameNS(DS_NS, "KeyInfo").item(0);
        Element otherSecurityTokenReference = prepend(keyInfo, OTHER_NAMESPACE, "other:SecurityTokenReference");
        prepend(otherSecurityTokenReference, WSSE_NS, "wsse:KeyIdentifier").setAttribute("ValueType", SUBJECT_KEY_IDENTIFIER_VALUE_TYPE);

        SecurityProfileMetadata metadata = soapElementsExtractorUtil.extractSecurityProfileMetadata(securityHeader);

        assertEquals(SecurityTokenReferenceEnum.BINARY_SECURITY_TOKEN, metadata.getSignatureCertificateReferenceType(),
                "The certificate reference type must be the one of the wsse:SecurityTokenReference");
    }

    private void assertRsaMetadata(SecurityProfileMetadata metadata) {
        assertEquals(RSA_SHA256, metadata.getSignatureAlgorithm());
        assertEquals(RSA_OAEP, metadata.getEncryptionKeyTransportAlgorithm());
        assertEquals(MGF1_SHA256, metadata.getEncryptionMGFAlgorithm());
        assertEquals(SHA256, metadata.getEncryptionDigestAlgorithm());
    }

    /**
     * Creates an element and inserts it as the first child of the given parent.
     */
    private Element prepend(Element parent, String namespace, String qualifiedName) {
        Element element = parent.getOwnerDocument().createElementNS(namespace, qualifiedName);
        parent.insertBefore(element, parent.getFirstChild());
        return element;
    }

    private Element securityHeader(Document document) {
        return (Element) document.getElementsByTagNameNS(WSSE_NS, "Security").item(0);
    }

    private Document loadEnvelope(String envelopeResource) throws Exception {
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(envelopeResource)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + envelopeResource);
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(inputStream);
        }
    }
}
