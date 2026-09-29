package eu.domibus.test.common;

import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.core.certificate.CertificateHelper;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Optional;

import static eu.domibus.core.certificate.CertificateHelper.StoreType.JKS;

import static eu.domibus.core.certificate.CertificateHelper.StoreType.JKS;

/**
 * @author Sebastian-Ion TINCU
 * @since 5.2.2
 */
public class CertificateTestUtils {

    /**
     * Loads a certificate from a JKS file
     * @param filePath path to the file representing the keystore
     * @param password the password to open the keystore
     * @param alias the name of the certificate
     */
    public static X509Certificate loadCertificateFromPKCS12File(String filePath, String alias, String password) {
        try {
            KeyStore keyStore = loadKeyStoreFromFile(filePath, password, "PKCS12");

            Certificate cert = keyStore.getCertificate(alias);

            return (X509Certificate) cert;
        } catch (KeyStoreException | CertificateException | IOException | NoSuchAlgorithmException e) {
            throw new DomibusCertificateException("Could not load certificate from file " + filePath + ", alias " + alias, e);
        }
    }

    /*
     * Loads a keystore from a JKS file
     */
    public static KeyStore loadKeyStoreFromJKSFile(String filePath, String password) {
        try {
            return loadKeyStoreFromFile(filePath, password, JKS.name());
        } catch (KeyStoreException | CertificateException | IOException | NoSuchAlgorithmException e) {
            throw new DomibusCertificateException("Could not load keystore from file " + filePath, e);
        }
    }

    /*
     * Loads a keystore from a file
     */
    public static KeyStore loadKeyStoreFromFile(String filePath, String password, String keystoreType) throws CertificateException, IOException, NoSuchAlgorithmException, KeyStoreException {
        InputStream inputStream = getKeystoreContent(filePath);

        try (InputStream in = inputStream) {
            KeyStore keyStore = KeyStore.getInstance(keystoreType);
            keyStore.load(in, Optional.ofNullable(password)
                                            .map(String::toCharArray)
                                            .orElse(new char[0]));
            return keyStore;
        }
    }

    public static InputStream getKeystoreContent(String filePath) throws FileNotFoundException {
        InputStream inputStream;
        try {
            inputStream = new FileInputStream(filePath);
        } catch (FileNotFoundException e) {
            inputStream = CertificateTestUtils.class.getClassLoader().getResourceAsStream(filePath);
            if (inputStream == null) {
                throw new FileNotFoundException("Keystore not found at [" + filePath + "] on the filesystem or classpath");
            }
        }
        return inputStream;
    }
}
