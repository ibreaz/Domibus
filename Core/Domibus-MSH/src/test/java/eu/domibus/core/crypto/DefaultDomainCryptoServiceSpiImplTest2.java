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

public class DefaultDomainCryptoServiceSpiImplTest2 {

    private static final String MESSAGING_ID = "id-b694343d-9ed5-41f2-b56b-c680293c98fa";

    /**
     * Computes the SHA-256 digest (Base64) of the eb:Messaging element with the known wsu:Id
     * using Exclusive XML Canonicalization (omit comments).
     */
    private String computeDigest(Document doc) throws Exception {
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
                "//eb:Messaging[@wsu:Id='" + MESSAGING_ID + "']",
                doc,
                XPathConstants.NODE
        );

        if (messaging == null) {
            throw new IllegalStateException("Messaging element not found");
        }

        Canonicalizer c14n = Canonicalizer.getInstance(Canonicalizer.ALGO_ID_C14N_EXCL_OMIT_COMMENTS);
        ByteArrayOutputStream c14nOut = new ByteArrayOutputStream();
        c14n.canonicalizeSubtree(messaging, c14nOut);
        byte[] c14nBytes = c14nOut.toByteArray();
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(c14nBytes);
        return Base64.getEncoder().encodeToString(digest);
    }

    @Test
    public void calculateDigest() throws Exception {
        Init.init();
        // Inline XML
        Document inlineDoc = StaxUtils.read(getClass().getClassLoader()
                .getResourceAsStream("1_Outbound_msg_in_error_enc_removed-inline.xml"));
        String inlineDigest = computeDigest(inlineDoc);
        System.out.println("Outbound_msg_in_error_enc_removed-inline digest:  " + inlineDigest);

        // Pretty-printed XML
        Document regularDoc = StaxUtils.read(getClass().getClassLoader()
                .getResourceAsStream("1_Outbound_msg_in_error_enc_removed.xml"));
        String regularDigest = computeDigest(regularDoc);
        System.out.println("Outbound_msg_in_error_enc_removed digest: " + regularDigest);

        System.out.println("TIBCO digest:      WecvJMETaTfRDqfyEGxYbbJuHm8I4nkEo/2LbOyyBfY=");
        System.out.println("Domibus  digest:   u4yCDJoNP0qKjMdjdrMsABg8r1pKrLgb6jfqd6Vgm+M=");
    }
}