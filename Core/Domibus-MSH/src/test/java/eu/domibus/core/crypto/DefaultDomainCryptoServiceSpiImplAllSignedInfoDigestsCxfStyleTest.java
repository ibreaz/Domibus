package eu.domibus.core.crypto;

import org.apache.cxf.staxutils.StaxUtils;
import org.apache.xml.security.Init;
import org.apache.xml.security.signature.XMLSignature;
import org.apache.xml.security.signature.SignedInfo;
import org.apache.xml.security.signature.Reference;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.File;
import java.io.FileInputStream;
import java.net.URL;
import java.util.Iterator;

import static org.junit.Assert.*;

/**
 * Verifies all ds:SignedInfo Reference digests for every XML file in TIBCO_RECEIPT,
 * mimicking the Domibus CXF interceptor behavior by leveraging Apache Santuario's
 * SignedInfo.verifyReferences().
 */
public class DefaultDomainCryptoServiceSpiImplAllSignedInfoDigestsCxfStyleTest {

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
        NodeList all = doc.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            if (el.hasAttribute("Id")) el.setIdAttribute("Id", true);
            if (el.hasAttribute("ID")) el.setIdAttribute("ID", true);
            if (el.hasAttribute("id")) el.setIdAttribute("id", true);
            if (el.hasAttributeNS(WSU_NS, "Id")) el.setIdAttributeNS(WSU_NS, "Id", true);
        }
    }

    @Test
    public void verifyAllSignedInfoDigestsAcrossReceiptFiles() throws Exception {
        Init.init();

        // Discover XML files under TIBCO_RECEIPT on classpath
        ClassLoader cl = getClass().getClassLoader();
        URL dirUrl = cl.getResource("TIBCO_RECEIPT");
        if (dirUrl == null) {
            System.out.println("[INFO] TIBCO_RECEIPT folder not found on classpath; skipping test.");
            return; // Allow environments where resources might be filtered out
        }

        File dir = new File(dirUrl.toURI());
        File[] xmlFiles = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".xml"));
        if (xmlFiles == null || xmlFiles.length == 0) {
            System.out.println("[INFO] No XML files in TIBCO_RECEIPT at: " + dir.getAbsolutePath());
            return;
        }

        XPathFactory xpf = XPathFactory.newInstance();
        XPath xpath = xpf.newXPath();
        xpath.setNamespaceContext(ns());

        for (File xmlFile : xmlFiles) {
            try (FileInputStream fis = new FileInputStream(xmlFile)) {
                Document doc = StaxUtils.read(fis);
                markIdAttributes(doc);

                NodeList signatures = (NodeList) xpath.evaluate("//ds:Signature", doc, XPathConstants.NODESET);
                assertTrue("No ds:Signature elements found in " + xmlFile.getName(), signatures.getLength() > 0);

                System.out.println("[SIGNEDINFO] File=" + xmlFile.getName() + ", signatures=" + signatures.getLength());

                for (int i = 0; i < signatures.getLength(); i++) {
                    Element sigEl = (Element) signatures.item(i);
                    XMLSignature signature = new XMLSignature(sigEl, "");
                    SignedInfo si = signature.getSignedInfo();
                    assertNotNull("SignedInfo missing in signature index " + i + " of file " + xmlFile.getName(), si);

                    // Log all references
                    int refCount = si.getLength();
                    System.out.println("  - Signature[" + i + "] references=" + refCount);
                    for (int r = 0; r < refCount; r++) {
                        Reference ref = si.item(r);
                        String uri = ref.getURI();
                        System.out.println("    * Ref[" + r + "] URI=" + uri + ", DigestValue=" + ref.getDigestValue());
                    }

                    // Verify all references in the SignedInfo (as done by CXF interceptor)
                    boolean refsOk = si.verifyReferences();
                    assertTrue("SignedInfo reference digest verification failed for signature index " + i +
                                    " in file " + xmlFile.getName(), refsOk);
                }
            }
        }
    }
}
