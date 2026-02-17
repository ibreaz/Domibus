package eu.domibus.core.crypto;

import org.apache.cxf.staxutils.StaxUtils;
import org.apache.xml.security.Init;
import org.apache.xml.security.c14n.Canonicalizer;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Iterator;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

public class DefaultDomainCryptoServiceSpiImplTest2 {

    @Test
    public void calculateDigest() throws Exception {
        Init.init();
        Document doc = StaxUtils.read(getClass().getClassLoader()
                .getResourceAsStream("Outbound_msg_in_error_enc_removed.xml"));

        XPathFactory xpf = XPathFactory.newInstance();
        XPath xpath = xpf.newXPath();

        xpath.setNamespaceContext(new NamespaceContext() {
            public String getNamespaceURI(String prefix) {
                if ("eb".equals(prefix))
                    return "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
                if ("wsu".equals(prefix))
                    return "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
                return XMLConstants.NULL_NS_URI;
            }
            public String getPrefix(String uri) { return null; }
            public Iterator<String> getPrefixes(String uri) { return null; }
        });

        Element messaging = (Element) xpath.evaluate(
                "//eb:Messaging[@wsu:Id='id-b694343d-9ed5-41f2-b56b-c680293c98fa']",
                doc,
                XPathConstants.NODE
        );

        if (messaging == null) {
            throw new IllegalStateException("Messaging element not found");
        }

        // Explore both options: without canonicalization and with canonicalization
        // 1) Compute digest WITHOUT canonicalization (raw DOM serialization)
        TransformerFactory tf = TransformerFactory.newInstance();
        Transformer transformer = tf.newTransformer();
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        transformer.transform(new DOMSource(messaging), new StreamResult(rawOut));
        byte[] rawBytes = rawOut.toByteArray();
        byte[] rawDigest = MessageDigest.getInstance("SHA-256").digest(rawBytes);
        String base64RawDigest = Base64.getEncoder().encodeToString(rawDigest);
        System.out.println("Computed digest without canonicalization => " + base64RawDigest);

        // 2) Compute digest WITH exclusive canonicalization (as used by XML Signature)
        Canonicalizer canon = Canonicalizer.getInstance(Canonicalizer.ALGO_ID_C14N_EXCL_OMIT_COMMENTS); // http://www.w3.org/2001/10/xml-exc-c14n#
        ByteArrayOutputStream c14nOut = new ByteArrayOutputStream();
        canon.canonicalizeSubtree(messaging, c14nOut);
        byte[] canonicalizedBytes = c14nOut.toByteArray();
        byte[] canonicalDigest = MessageDigest.getInstance("SHA-256").digest(canonicalizedBytes);
        String base64CanonicalDigest = Base64.getEncoder().encodeToString(canonicalDigest);
        System.out.println("Computed digest with canonicalization    => " + base64CanonicalDigest);

        System.out.println("Expected digest:   WecvJMETaTfRDqfyEGxYbbJuHm8I4nkEo/2LbOyyBfY=");
        System.out.println("Domibus  digest:   u4yCDJoNP0qKjMdjdrMsABg8r1pKrLgb6jfqd6Vgm+M=");
    }
}