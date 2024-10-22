package eu.domibus.user;

import org.apache.commons.io.IOUtils;
import org.apache.xml.security.c14n.CanonicalizationException;
import org.apache.xml.security.c14n.Canonicalizer;
import org.apache.xml.security.c14n.InvalidCanonicalizerException;
import org.apache.xml.security.parser.XMLParserException;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public class DigestTestIT {

    public static void main(String[] args) {
        try {
            //string to input stream
            String inputString = "<test>value</test>";
            boolean result = compressAndVerifyDigestWithXmlCanonicalize(new ByteArrayInputStream(inputString.getBytes(StandardCharsets.UTF_8)));
            System.out.println("Digest verification result: " + result);
        } catch (IOException | NoSuchAlgorithmException | InvalidCanonicalizerException | XMLParserException |
                 CanonicalizationException e) {
            e.printStackTrace();
        }
    }

    public static boolean compressAndVerifyDigestWithXmlCanonicalize(InputStream inputStreamContent) throws IOException, NoSuchAlgorithmException, InvalidCanonicalizerException, XMLParserException, CanonicalizationException {
        // Compute digest and write compressed file
        final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();

        Canonicalizer.registerDefaultAlgorithms();

        // Create a canonicalizer instance
        Canonicalizer canonicalizer = Canonicalizer.getInstance("http://www.w3.org/2001/10/xml-exc-c14n#");
        //we use a byte array so that we can read the input stream multiple times
        final byte[] inputContentByteArray = IOUtils.toByteArray(inputStreamContent);

        final ByteArrayOutputStream xmlContentCanonicalized = new ByteArrayOutputStream();
        canonicalizer.canonicalize(inputContentByteArray, xmlContentCanonicalized, true);

        inputStreamContent = new ByteArrayInputStream(inputContentByteArray);;
        try (GZIPOutputStream gzipOutputStream = new GZIPOutputStream(byteArrayOutputStream)) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = inputStreamContent.read(buffer)) != -1) {
                gzipOutputStream.write(buffer, 0, len);
            }
        }

        // Get the initial digest
        MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
        messageDigest.update(xmlContentCanonicalized.toByteArray());
        byte[] initialDigest = messageDigest.digest();
        String initialDigestBase64 = Base64.getEncoder().encodeToString(initialDigest);

        // Read compressed file and compute digest
        messageDigest.reset();

        byte[] receivedContentDecompressed = null;
        try (final GZIPInputStream gzipInputStream = new GZIPInputStream(new ByteArrayInputStream(byteArrayOutputStream.toByteArray()))) {
            receivedContentDecompressed = IOUtils.toByteArray(gzipInputStream);
        }
        System.out.println("Received content: " + new String(receivedContentDecompressed, StandardCharsets.UTF_8));

        final ByteArrayOutputStream receivedXmlContentCanonicalized = new ByteArrayOutputStream();
        canonicalizer.canonicalize(receivedContentDecompressed, receivedXmlContentCanonicalized, true);

        // Get the computed digest
        messageDigest.update(receivedXmlContentCanonicalized.toByteArray());
        byte[] computedDigest = messageDigest.digest();
        String computedDigestBase64 = Base64.getEncoder().encodeToString(computedDigest);

        // Compare digests
        return initialDigestBase64.equals(computedDigestBase64);
    }

    public static boolean compressAndVerifyDigest(InputStream inputStreamContent) throws IOException, NoSuchAlgorithmException {
        // Compute digest and write compressed file
        final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();

        MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");

        try (GZIPOutputStream gzipOutputStream = new GZIPOutputStream(byteArrayOutputStream);
             DigestOutputStream digestOutputStream = new DigestOutputStream(gzipOutputStream, messageDigest);) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = inputStreamContent.read(buffer)) != -1) {
                digestOutputStream.write(buffer, 0, len);
            }
        }

        // Get the initial digest
        byte[] initialDigest = messageDigest.digest();
        String initialDigestBase64 = Base64.getEncoder().encodeToString(initialDigest);

        // Read compressed file and compute digest
        messageDigest.reset();
        try (DigestInputStream digestInputStream = new DigestInputStream(new GZIPInputStream(new ByteArrayInputStream(byteArrayOutputStream.toByteArray())), messageDigest)) {
            byte[] buffer = new byte[1024];
            while (digestInputStream.read(buffer) != -1) {
                // Reading the file to compute digest
            }
        }

        // Get the computed digest
        byte[] computedDigest = messageDigest.digest();
        String computedDigestBase64 = Base64.getEncoder().encodeToString(computedDigest);

        // Compare digests
        return initialDigestBase64.equals(computedDigestBase64);
    }
}
