package eu.domibus.core.crypto.spi.dss;

import eu.domibus.test.AbstractIT;
import org.springframework.test.context.ContextConfiguration;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;

@ContextConfiguration(classes = {DssConfiguration.class, DomibusDssTestConfiguration.class})
public abstract class AbstractDssIT extends AbstractIT {

    protected X509Certificate[] loadCertificates(String keyStoreType, String resourcePath, String[] aliases, String password) throws Exception {
        ClassLoader classLoader = getClass().getClassLoader();
        InputStream inputStream = classLoader.getResourceAsStream(resourcePath);
        KeyStore keyStore = KeyStore.getInstance(keyStoreType);
        keyStore.load(inputStream, password.toCharArray());

        X509Certificate[] x509Certificates = new X509Certificate[aliases.length];
        for (int i = 0; i < aliases.length; i++) {
            String alias = aliases[i];
            Certificate certificate = keyStore.getCertificate(alias);
            if (certificate instanceof X509Certificate) {
                x509Certificates[i] = (X509Certificate) certificate;
            } else {
                throw new Exception("Certificate with alias " + alias + " is not an X.509 certificate");
            }
        }

        return x509Certificates;
    }


    protected X509Certificate[] loadCertificateChain(String keyStoreType, String resourcePath, String alias, String password) throws Exception {
        ClassLoader classLoader = getClass().getClassLoader();
        InputStream inputStream = classLoader.getResourceAsStream(resourcePath);
        KeyStore keyStore = KeyStore.getInstance(keyStoreType);
        keyStore.load(inputStream, password.toCharArray());

        // Get the certificate chain
        Certificate[] chain = keyStore.getCertificateChain(alias);

        if (chain == null) {
            throw new Exception("Certificate chain not found for alias: " + alias);
        }

        // Convert the certificates to X509Certificates
        X509Certificate[] x509Certificates = new X509Certificate[chain.length];
        for (int i = 0; i < chain.length; i++) {
            if (chain[i] instanceof X509Certificate) {
                x509Certificates[i] = (X509Certificate) chain[i];
            } else {
                throw new Exception("Certificate at position " + i + " is not an X.509 certificate");
            }
        }

        return x509Certificates;
    }
}
