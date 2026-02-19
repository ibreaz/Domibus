package eu.domibus.core.crypto;

import org.apache.cxf.staxutils.StaxUtils;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.common.crypto.CryptoFactory;
import org.apache.xml.security.Init;
import org.apache.xml.security.signature.XMLSignature;
import org.apache.xml.security.keys.KeyInfo;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Iterator;
import java.util.Properties;

import static org.junit.Assert.*;

/**
 * Validates the receipt signature using a CXF/WSS4J-like approach used by Domibus interceptors:
 * 1) Validate the XML Signature value using Apache Santuario.
 * 2) Extract the signing certificate from KeyInfo and verify trust against a WSS4J Merlin truststore.
 */
public class DefaultDomainCryptoServiceSpiImplReceiptSignatureCxfStyleTest {

    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";

    private static NamespaceContext ns() {
        return new NamespaceContext() {
            public String getNamespaceURI(String prefix) {
                if ("ds".equals(prefix)) return DS_NS;
                if ("wsu".equals(prefix)) return WSU_NS;
                if ("S12".equals(prefix)) return "http://www.w3.org/2003/05/soap-envelope";
                if ("eb".equals(prefix)) return "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
                if ("ebbp".equals(prefix)) return "http://docs.oasis-open.org/ebxml-bp/ebbp-signals-2.0";
                return XMLConstants.NULL_NS_URI;
            }

            public String getPrefix(String uri) { return null; }

            public Iterator<String> getPrefixes(String uri) { return null; }
        };
    }

    private static void markIdAttributes(Document doc) {
        for (int i = 0; i < doc.getElementsByTagName("*").getLength(); i++) {
            Element el = (Element) doc.getElementsByTagName("*").item(i);
            if (el.hasAttribute("Id")) el.setIdAttribute("Id", true);
            if (el.hasAttribute("ID")) el.setIdAttribute("ID", true);
            if (el.hasAttribute("id")) el.setIdAttribute("id", true);
            if (el.hasAttributeNS(WSU_NS, "Id")) el.setIdAttributeNS(WSU_NS, "Id", true);
        }
    }

    private Crypto buildTrustCrypto(ClassLoader cl) throws Exception {
        // Copy truststore.p12 from classpath to a temp file because Merlin expects a file path
        Path tmp = Files.createTempFile("domibus-receipt-truststore-", ".p12");
        try (InputStream is = cl.getResourceAsStream("TIBCO_RECEIPT/truststore.p12")) {
            assertNotNull("truststore.p12 not found in test resources under TIBCO_RECEIPT", is);
            Files.copy(is, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }

        Properties props = new Properties();
        props.setProperty("org.apache.wss4j.crypto.merlin.load.cacerts", "false");
        props.setProperty("org.apache.wss4j.crypto.merlin.truststore.type", "pkcs12");
        props.setProperty("org.apache.wss4j.crypto.merlin.truststore.password", "test123");
        props.setProperty("org.apache.wss4j.crypto.merlin.truststore.file", tmp.toAbsolutePath().toString());

        // Use CryptoFactory to instantiate Merlin from properties (compatible with project WSS4J version)
        props.setProperty("org.apache.wss4j.crypto.provider", Merlin.class.getName());
        return CryptoFactory.getInstance(props);
    }

    private X509Certificate loadClientCertificate(ClassLoader cl) throws Exception {
        try (InputStream ksIs = cl.getResourceAsStream("TIBCO_RECEIPT/truststore.p12")) {
            assertNotNull("truststore.p12 not found in test resources under TIBCO_RECEIPT", ksIs);
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(ksIs, "test123".toCharArray());
            java.security.cert.Certificate cert = ks.getCertificate("client");
            assertNotNull("Certificate with alias 'client' not found in truststore.p12", cert);
            return (X509Certificate) cert;
        }
    }

    @Test
    public void testValidateReceiptSignatureLikeCxfInterceptor() throws Exception {
        Init.init();

        ClassLoader cl = getClass().getClassLoader();
        try (InputStream xmlIs = cl.getResourceAsStream("TIBCO_RECEIPT/receipt_from_log.xml")) {
            assertNotNull("receipt_from_log.xml not found in test resources under TIBCO_RECEIPT", xmlIs);
            Document doc = StaxUtils.read(xmlIs);

            markIdAttributes(doc);

            // Locate the Signature similarly to interceptor (by Id or first signature)
            XPathFactory xpf = XPathFactory.newInstance();
            XPath xpath = xpf.newXPath();
            xpath.setNamespaceContext(ns());
            String sigId = "SIG-46d55c50-c8ce-4967-b5e5-a268624a9ee6";
            Element sigEl = (Element) xpath.evaluate("//ds:Signature[@Id='" + sigId + "']", doc, XPathConstants.NODE);
            if (sigEl == null) {
                // fallback to the first signature if the specific Id is not present
                sigEl = (Element) xpath.evaluate("(//ds:Signature)[1]", doc, XPathConstants.NODE);
            }
            assertNotNull("ds:Signature element not found in receipt_from_log.xml", sigEl);

            // Build signature object and get signing cert from KeyInfo
            XMLSignature signature = new XMLSignature(sigEl, "");
            KeyInfo ki = signature.getKeyInfo();
            assertNotNull("KeyInfo missing in Signature", ki);
            X509Certificate signingCert = ki.getX509Certificate();
            if (signingCert == null) {
                // In Domibus receipt validation, the interceptor may use a configured certificate from truststore
                signingCert = loadClientCertificate(cl);
            }

            // 1) Verify XML Signature value using the public key (either from KeyInfo or configured truststore alias)
            PublicKey pk = signingCert.getPublicKey();
            assertTrue("XML Signature value check failed", signature.checkSignatureValue(pk));

            // 2) Verify trust using WSS4J Crypto (project version exposes verifyTrust with PublicKey)
            Crypto trustCrypto = buildTrustCrypto(cl);
            try {
                trustCrypto.verifyTrust(pk); // throws WSSecurityException on failure in this WSS4J version
            } catch (Exception ex) {
                fail("Signing certificate is not trusted by provided truststore: " + ex.getMessage());
            }
        }
    }
}
