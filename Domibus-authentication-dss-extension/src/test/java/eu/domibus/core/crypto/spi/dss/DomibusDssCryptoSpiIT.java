package eu.domibus.core.crypto.spi.dss;

import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.security.cert.X509Certificate;
import java.util.HashMap;

import static org.junit.Assert.assertThrows;

public class DomibusDssCryptoSpiIT extends AbstractDssIT {

    @Autowired
    DomibusDssCryptoSpi domibusDssCryptoProvider;

    @Autowired
    DssRefreshCommand dssRefreshCommand;


    @Test
    public void verifyTrustValidJKS() throws Exception {
        X509Certificate[] certificateChain = loadCertificateChain("JKS", "keystores/BE00000001_GOOD.jks", "be00000001", "test123");

        dssRefreshCommand.execute(new HashMap<>());

        domibusDssCryptoProvider.verifyTrust(certificateChain, false, null, null);
    }

    @Test
    public void verifyTrustValidP12() throws Exception {
        X509Certificate[] certificateChain = loadCertificateChain("PKCS12", "keystores/c2Fat10_java8.p12", "cesop-fr", "test123");

        dssRefreshCommand.execute(new HashMap<>());

        domibusDssCryptoProvider.verifyTrust(certificateChain, false, null, null);
    }

    @Test
    public void verifyTrustValidNL() throws Exception {
        String[] aliases = {"leaf", "ca1", "ca2", "root"};
        X509Certificate[] certificateChain = loadCertificates("JKS", "keystores/nl.jks", aliases, "test123");

        dssRefreshCommand.execute(new HashMap<>());

        domibusDssCryptoProvider.verifyTrust(certificateChain, false, null, null);
    }

    @Test
    public void verifyTrustNotValid() throws Exception {
        X509Certificate[] certificateChain = loadCertificateChain("JKS", "keystores/gateway_keystore.jks", "blue_gw", "test123");

        dssRefreshCommand.execute(new HashMap<>());

        assertThrows(eu.domibus.core.crypto.spi.model.AuthenticationException.class, () -> {
                domibusDssCryptoProvider.verifyTrust(certificateChain, false, null, null);
        });
    }

    // In JUnit 4.1 to have a parametrized test we need a separate class
    // So it's better to do like this to keep this code similar with the version using JUnit 5
    @Test
    public void verifyTrustValidClients() throws Exception {
        String[] storeNames = {"dhl_truststore.jks", "alarcon_truststore.jks", "aero_truststore.jks", "united_truststore.jks"};
        for (String storeName : storeNames) {
            String[] aliases = {"client", "ca", "root"};
            X509Certificate[] certificateChain = loadCertificates("JKS", "keystores/clients/" + storeName, aliases, "test123");

            dssRefreshCommand.execute(new HashMap<>());

            domibusDssCryptoProvider.verifyTrust(certificateChain, false, null, null);
        }
    }
}
