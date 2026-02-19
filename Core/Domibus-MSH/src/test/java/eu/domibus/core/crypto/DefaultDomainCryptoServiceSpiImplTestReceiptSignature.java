package eu.domibus.core.crypto;

import org.apache.cxf.staxutils.StaxUtils;
import org.apache.xml.security.Init;
import org.apache.xml.security.signature.XMLSignature;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.Iterator;

import static org.junit.Assert.*;

/**
 * Validates the ds:Signature with the given Id from the receipt_from_log.xml using
 * the certificate with alias "client" from truststore.p12 (password: test123).
 */
public class DefaultDomainCryptoServiceSpiImplTestReceiptSignature {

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
        // Mark common ID attributes so that Apache Santuario can resolve same-document references
        for (int i = 0; i < doc.getElementsByTagName("*").getLength(); i++) {
            Element el = (Element) doc.getElementsByTagName("*").item(i);
            if (el.hasAttribute("Id")) el.setIdAttribute("Id", true);
            if (el.hasAttribute("ID")) el.setIdAttribute("ID", true);
            if (el.hasAttribute("id")) el.setIdAttribute("id", true);
            if (el.hasAttributeNS(WSU_NS, "Id")) el.setIdAttributeNS(WSU_NS, "Id", true);
        }
    }

    @Test
    public void testValidateSpecificSignatureInReceipt() throws Exception {
        Init.init();

        // Load the receipt XML from test resources
        ClassLoader cl = getClass().getClassLoader();
        try (InputStream xmlIs = cl.getResourceAsStream("TIBCO_RECEIPT/receipt_from_log.xml")) {
            assertNotNull("receipt_from_log.xml not found in test resources under TIBCO_RECEIPT", xmlIs);
            Document doc = StaxUtils.read(xmlIs);

            // Ensure ID attributes are recognized
            markIdAttributes(doc);

            // Find the ds:Signature with the exact Id provided
            XPathFactory xpf = XPathFactory.newInstance();
            XPath xpath = xpf.newXPath();
            xpath.setNamespaceContext(ns());
            String sigId = "SIG-46d55c50-c8ce-4967-b5e5-a268624a9ee6";
            Element sigEl = (Element) xpath.evaluate("//ds:Signature[@Id='" + sigId + "']", doc, XPathConstants.NODE);
            assertNotNull("ds:Signature with Id '" + sigId + "' not found in receipt_from_log.xml", sigEl);

            // Load certificate from truststore.p12 (alias 'client', password 'test123')
            try (InputStream ksIs = cl.getResourceAsStream("TIBCO_RECEIPT/truststore.p12")) {
                assertNotNull("truststore.p12 not found in test resources under TIBCO_RECEIPT", ksIs);
                KeyStore ks = KeyStore.getInstance("PKCS12");
                char[] password = "test123".toCharArray();
                ks.load(ksIs, password);
                java.security.cert.Certificate cert = ks.getCertificate("client");
                assertNotNull("Certificate with alias 'client' not found in truststore.p12", cert);
                PublicKey publicKey = ((X509Certificate) cert).getPublicKey();

                // Verify XML Signature against the provided public key
                XMLSignature signature = new XMLSignature(sigEl, "");
                boolean valid = signature.checkSignatureValue(publicKey);
                assertTrue("XML Signature validation failed for Id '" + sigId + "'", valid);
            }
        }
    }
}
