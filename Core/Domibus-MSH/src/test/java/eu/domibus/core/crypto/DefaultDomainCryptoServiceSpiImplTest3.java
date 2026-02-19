package eu.domibus.core.crypto;

import org.apache.cxf.staxutils.StaxUtils;
import org.apache.xml.security.Init;
import org.apache.xml.security.c14n.Canonicalizer;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

public class DefaultDomainCryptoServiceSpiImplTest3 {

    /**
     * Computes the SHA-256 digest (Base64) of the eb:Messaging element with the known wsu:Id
     * using Exclusive XML Canonicalization (omit comments).
     */
    private String computeDigest(Document doc, String matchingExp) throws Exception {
        XPathFactory xpf = XPathFactory.newInstance();
        XPath xpath = xpf.newXPath();

        xpath.setNamespaceContext(new NamespaceContext() {
            public String getNamespaceURI(String prefix) {
                if ("eb".equals(prefix))
                    return "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
                if ("wsu".equals(prefix))
                    return "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
                if ("S12".equals(prefix))
                    return "http://www.w3.org/2003/05/soap-envelope";
                return XMLConstants.NULL_NS_URI;
            }
            public String getPrefix(String uri) { return null; }
            public Iterator<String> getPrefixes(String uri) { return null; }
        });

        Element messaging = (Element) xpath.evaluate(
                matchingExp,
                doc,
                XPathConstants.NODE
        );

        if (messaging == null) {
            throw new IllegalStateException("Messaging element not found");
        }

        // Prepare temp directory and write the element BEFORE canonicalization
        Path tempDir = Files.createTempDirectory("domibus-c14n-");
        Path beforePath = Files.createTempFile(tempDir, "before_", ".xml");
        Transformer tf = TransformerFactory.newInstance().newTransformer();
        try (FileOutputStream fos = new FileOutputStream(beforePath.toFile())) {
            tf.transform(new DOMSource(messaging), new StreamResult(fos));
        }
        System.out.println("[C14N-DUMP] Original element dumped to: " + beforePath.toAbsolutePath());

        Canonicalizer c14n = Canonicalizer.getInstance(Canonicalizer.ALGO_ID_C14N_EXCL_OMIT_COMMENTS);
        ByteArrayOutputStream c14nOut = new ByteArrayOutputStream();
        c14n.canonicalizeSubtree(messaging, c14nOut);
        byte[] c14nBytes = c14nOut.toByteArray();

        // Write the element AFTER canonicalization
        Path afterPath = Files.createTempFile(tempDir, "after_", ".xml");
        try (FileOutputStream fos = new FileOutputStream(afterPath.toFile())) {
            fos.write(c14nBytes);
        }
        System.out.println("[C14N-DUMP] Canonicalized element dumped to: " + afterPath.toAbsolutePath());

        byte[] digest = MessageDigest.getInstance("SHA-256").digest(c14nBytes);
        return Base64.getEncoder().encodeToString(digest);
    }

    @Test
    public void calculateDigest() throws Exception {
        Init.init();
        // Compute digest for all XML files under test resources folder TIBCO
        ClassLoader cl = getClass().getClassLoader();
        URL tibcoUrl = cl.getResource("TIBCO");
        if (tibcoUrl == null) {
            System.out.println("TIBCO resources folder not found on classpath");
            return;
        }

        File tibcoDir = new File(tibcoUrl.toURI());
        File[] xmlFiles = tibcoDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".xml"));
        if (xmlFiles == null || xmlFiles.length == 0) {
            System.out.println("No XML files found in TIBCO folder: [" + tibcoDir.getAbsolutePath() + "]");
            return;
        }

        // XPaths to try when computing the digest, each with an expected digest placeholder
        Map<String, String> xpaths = new LinkedHashMap<>();
        xpaths.put("//eb:Messaging[@wsu:Id='id-b694343d-9ed5-41f2-b56b-c680293c98fa']", "WecvJMETaTfRDqfyEGxYbbJuHm8I4nkEo/2LbOyyBfY=");
        xpaths.put("//S12:Body[@wsu:Id='id-a213702f-0783-4ea2-9b1b-63f567f3ab54']", "yR0+MeXVI9gyMQKIqFD11SrxDr8dF6V8KbJvQ/DX/gA=");
        xpaths.put("//eb:PartInfo[@href='cid:C5CC90DF-CA1B-46A7-A319-FD53502D6711-0']", "C4M2jVRG+yAZzpzgQjgV+2ouwpa4XGBpEzwAqmpVP2g=");

        for (Map.Entry<String, String> entry : xpaths.entrySet()) {
            String matchingExp = entry.getKey();
            String expectedDigest = entry.getValue();
            System.out.println("\n\nXPath [" + matchingExp + "] expectedDigest=[" + expectedDigest + "]");
            for (File xmlFile : xmlFiles) {
                try (FileInputStream fis = new FileInputStream(xmlFile)) {
                    Document doc = StaxUtils.read(fis);
                    try {
                        String digest = computeDigest(doc, matchingExp);
                        System.out.println("Digest=" + digest + " for file [" + xmlFile.getName() + "]");
                    } catch (IllegalStateException notFound) {
                        System.out.println("No matching element for XPath [" + matchingExp + "] in file [" + xmlFile.getName() + "]: " + notFound.getMessage());
                    }
                } catch (Exception ex) {
                    System.out.println("Failed to process file [" + xmlFile.getName() + "] while computing digest for XPath [" + matchingExp + "]");
                }
            }
        }
    }
}