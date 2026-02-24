package eu.domibus.core.crypto;

import org.apache.cxf.staxutils.StaxUtils;
import org.apache.xml.security.Init;
import org.apache.xml.security.c14n.Canonicalizer;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Iterator;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class DefaultDomainCryptoServiceSpiImplTest3 {

    private static NamespaceContext ns() {
        return new NamespaceContext() {
            public String getNamespaceURI(String prefix) {
                if ("eb".equals(prefix))
                    return "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
                if ("wsu".equals(prefix))
                    return "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
                if ("S12".equals(prefix))
                    return "http://www.w3.org/2003/05/soap-envelope";
                if ("ds".equals(prefix))
                    return "http://www.w3.org/2000/09/xmldsig#";
                return XMLConstants.NULL_NS_URI;
            }

            public String getPrefix(String uri) { return null; }

            public Iterator<String> getPrefixes(String uri) { return null; }
        };
    }

    private static String sha256Base64(byte[] input) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(input);
        return Base64.getEncoder().encodeToString(digest);
    }

    private static String canonicalizedDigest(Element element) throws Exception {
        Canonicalizer c14n = Canonicalizer.getInstance(Canonicalizer.ALGO_ID_C14N_EXCL_OMIT_COMMENTS);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        c14n.canonicalizeSubtree(element, out);
        
        byte[] canonicalized = out.toByteArray();
        // Write the canonicalized bytes to a temporary file (best-effort; ignore failures)
        try {
            File tmp = File.createTempFile("canonicalized-", ".xml");
            Files.write(tmp.toPath(), canonicalized);
            System.out.println("Canonicalized XML written to: " + tmp.getAbsolutePath());
        } catch (Exception ex) {
            System.out.println("Skipping write of canonicalized XML to disk: " + ex.getMessage());
        }

        return sha256Base64(canonicalized);
    }

    @Test
    public void verifyAllSignedInfoDigestsInReceiptFiles() throws Exception {
        Init.init();

        // Look for XML receipt files under test resources folder TIBCO_RECEIPT
        ClassLoader cl = getClass().getClassLoader();
        URL dirUrl = cl.getResource("TIBCO_RECEIPT");
        if (dirUrl == null) {
            System.out.println("TIBCO_RECEIPT resources folder not found on classpath");
            return; // no-op in environments where resources are missing
        }

        File dir = new File(dirUrl.toURI());
        File[] xmlFiles = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".xml"));
        if (xmlFiles == null || xmlFiles.length == 0) {
            System.out.println("No XML files found in TIBCO_RECEIPT folder: [" + dir.getAbsolutePath() + "]");
            return;
        }

        XPathFactory xpf = XPathFactory.newInstance();
        XPath xpath = xpf.newXPath();
        xpath.setNamespaceContext(ns());

        for (File xmlFile : xmlFiles) {
            try (FileInputStream fis = new FileInputStream(xmlFile)) {
                Document doc = StaxUtils.read(fis);

                // Find all ds:Reference elements under any ds:SignedInfo in the document
                NodeList refs = (NodeList) xpath.evaluate("//ds:SignedInfo/ds:Reference", doc, XPathConstants.NODESET);
                System.out.println("[SIGNEDINFO] File=" + xmlFile.getName() + ", references count=" + refs.getLength());

                for (int i = 0; i < refs.getLength(); i++) {
                    Element ref = (Element) refs.item(i);
                    String uri = ref.getAttribute("URI");
                    // Only test internal document references of the form #id
                    if (uri == null || !uri.startsWith("#")) {
                        System.out.println(" - Skipping non-internal or missing URI: " + uri);
                        continue;
                    }
                    String id = uri.substring(1);

                    // Try common ID attribute names/namespaces
                    Element target = (Element) xpath.evaluate(
                            "//*[@wsu:Id='" + id + "' or @Id='" + id + "' or @ID='" + id + "' or @id='" + id + "']",
                            doc,
                            XPathConstants.NODE);

                    assertNotNull("Target element for URI '" + uri + "' not found in file " + xmlFile.getName(), target);

                    String expectedDigest = xpath.evaluate("normalize-space(ds:DigestValue)", ref);
                    assertNotNull("DigestValue missing for reference '" + uri + "' in file " + xmlFile.getName(), expectedDigest);

                    String actualDigest = canonicalizedDigest(target);
                    if (expectedDigest.equals(actualDigest)) {
                        System.out.println("OK - URI=" + uri + " expected=" + expectedDigest + " actual=" + actualDigest);
                    } else {
                        System.out.println("Error - URI=" + uri + " expected=" + expectedDigest + " actual=" + actualDigest);
                    }
                    assertEquals("Digest mismatch for URI '" + uri + "' in file " + xmlFile.getName(), expectedDigest, actualDigest);
                }
            }
        }
    }
}