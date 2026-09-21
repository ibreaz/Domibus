package eu.domibus.core.util;

import eu.domibus.api.crypto.TLSGenericSSLContext;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.proxy.DomibusProxyService;
import eu.domibus.core.proxy.ProxyUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509CRL;

import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class HttpUtilImplTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(HttpUtilImplTest.class);


    private static final String RESOURCE_PATH = "src/main/conf/domibus/keystore/";
    private static final String TEST_TRUSTSTORE = "gateway_truststore.p12";
    private static final String TEST_TRUSTSTORE_PASSWD = "test123";

    @InjectMocks
    HttpUtilImpl httpUtil;

    @Mock
    ProxyUtil proxyUtil;

    @Mock
    DomibusProxyService domibusProxyService;

    @Mock
    MultiDomainCryptoService multiDomainCertificateProvider;

    @Mock
    DomainContextProvider domainProvider;

    @Mock
    TLSGenericSSLContext tlsGenericSSLContext;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    @Disabled
    public void testDownloadCRLViaProxy() throws Exception {
        when(domibusProxyService.useProxy()).thenReturn(true);
        when(proxyUtil.getConfiguredProxy()).thenReturn(new HttpHost("158.169.9.13", 8012));
        when(proxyUtil.getConfiguredCredentialsProvider()).thenReturn(getTestCredentialsProvider());
        String url = "http://onsitecrl.verisign.com/offlineca/NATIONALITANDTELECOMAGENCYPEPPOLRootCA.crl";
        ByteArrayInputStream inputStream = httpUtil.downloadURL(url);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509CRL x509CRL = (X509CRL) cf.generateCRL(inputStream);
        System.out.println(x509CRL);

        inputStream = httpUtil.downloadURL(url);
        System.out.println(inputStream);
        x509CRL = (X509CRL) cf.generateCRL(inputStream);
        System.out.println(x509CRL);

    }

    protected CredentialsProvider getTestCredentialsProvider() {
        CredentialsProvider credsProvider = new BasicCredentialsProvider();
        credsProvider.setCredentials(new AuthScope("158.169.9.13", 8012),
                new UsernamePasswordCredentials("baciuco", "pass"));

        return credsProvider;
    }

    @Test
    @Disabled("EDELIVERY-8825 testDownloadCRLHttps: fix local run")
    public void testDownloadCRLHttps() throws Exception {
        String url = "http://onsitecrl.verisign.com/offlineca/NATIONALITANDTELECOMAGENCYPEPPOLRootCA.crl";
        /* Added this crl file to git so we have it on https and use it for testing */
        String urlSSL = "https://ec.europa.eu/digital-building-blocks/code/projects/EDELIVERY/repos/domibus/browse/Domibus-MSH-test/src/main/resources/crls/NATIONALITANDTELECOMAGENCYPEPPOLRootCA.crl?at=3c7eae7c00e7425593436a1f469ba269834ece90&raw";

        /* Local SoapUI mock endpoints for http and https, EDELIVERY-4830 */
        //String url = "https://localhost:8555/crltest";
        //String urlSSL = "http://localhost:8089/crltest";

        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        try (FileInputStream instream = new FileInputStream(RESOURCE_PATH + TEST_TRUSTSTORE)) {
            trustStore.load(instream, TEST_TRUSTSTORE_PASSWD.toCharArray());
        }
        when(domibusProxyService.useProxy()).thenReturn(false);
        when(domainProvider.getCurrentDomain()).thenReturn(DomainService.DEFAULT_DOMAIN);
        when(multiDomainCertificateProvider.getTrustStore(DomainService.DEFAULT_DOMAIN)).thenReturn(trustStore);

        ByteArrayInputStream inputStream = httpUtil.downloadURL(url);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509CRL x509CRL = (X509CRL) cf.generateCRL(inputStream);
        LOG.info(x509CRL.toString());

        ByteArrayInputStream inputStreamSSL = httpUtil.downloadURL(urlSSL);
        CertificateFactory cfSSL = CertificateFactory.getInstance("X.509");
        X509CRL x509CRLSSL = (X509CRL) cfSSL.generateCRL(inputStreamSSL);
        LOG.info(x509CRLSSL.toString());

        Assertions.assertEquals(x509CRLSSL, x509CRL);
    }
}
