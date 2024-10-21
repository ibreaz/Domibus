package eu.domibus.user;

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
            boolean result = compressAndVerifyDigest(new ByteArrayInputStream(inputString.getBytes(StandardCharsets.UTF_8)));
            System.out.println("Digest verification result: " + result);
        } catch (IOException | NoSuchAlgorithmException e) {
            e.printStackTrace();
        }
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
