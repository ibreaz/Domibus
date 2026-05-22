package eu.domibus.core.certificate.revocation.crl;

import eu.domibus.api.util.HttpUtil;
import eu.domibus.core.certificate.revocation.DomibusCertificateRevocationCheckException;
import eu.domibus.test.common.PKIUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.cache.CacheManager;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.net.URL;
import java.security.Security;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

/**
 * Created by Cosmin Baciu on 07-Jul-16.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CRLUtilTest {

    @InjectMocks
    private CRLUtil crlUtil;

    @Mock
    private HttpUtil httpUtil;

    @Mock
    private CacheManager cacheManager;

    private PKIUtil pkiUtil = new PKIUtil();

    @BeforeEach
    public void init() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testDownloadCRLWithNullUrl(@Mock final URL crlUrl) throws Exception {
        final String crlUrlString = "file://test";
        when(crlUtil.getCrlURL(crlUrlString)).thenReturn(null);

        Assertions.assertThrows(DomibusCertificateRevocationCheckException.class, () -> crlUtil.downloadCRL(crlUrlString, false));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDownloadCRL(@Mock final URL crlUrl) throws Exception {
        X509CRL crl = pkiUtil.createCRL(Arrays.asList(new BigInteger("0400000000011E44A5E405", 16),
                new BigInteger("0400000000011E44A5E404", 16)));
        final ByteArrayInputStream inputStream = new ByteArrayInputStream(crl.getEncoded());

        final String crlUrlString = "file://test";

        when(crlUrl.openStream()).thenReturn(inputStream);

        when(crlUtil.getCrlURL(crlUrlString)).thenReturn(crlUrl);

        X509CRL x509CRL = crlUtil.downloadCRL(crlUrlString, false);
        assertNotNull(x509CRL);
        assertEquals(crl, x509CRL);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetCrlUrl() throws Exception {
        //prepare
        final String classPathResource = "test.crl";
        when(crlUtil.getResourceFromClasspath(classPathResource)).thenReturn(new URL("file://test"));

        //test
        URL httpCrlURL = crlUtil.getCrlURL("http://domain.crl");
        assertNotNull(httpCrlURL);
        URL httpsCrlURL = crlUtil.getCrlURL("https://domain.crl");
        assertNotNull(httpsCrlURL);
        URL ftpCrlURL = crlUtil.getCrlURL("ftp://domain.crl");
        assertNotNull(ftpCrlURL);
        URL fileCrlURL = crlUtil.getCrlURL("file://domain.crl");
        assertNotNull(fileCrlURL);

        URL classpathCrlURL = crlUtil.getCrlURL(classPathResource);
        assertNotNull(classpathCrlURL);
    }

    @Test
    public void testGetCRLDistributionPoints() throws Exception {
        //prepare
        String crlUrl1 = "http://domain1.crl";
        String crlUrl2 = "http://domain2.crl";
        List<String> crlUrlList = Arrays.asList(crlUrl1, crlUrl2);
        X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, crlUrlList);

        //test
        List<String> crlDistributionPoints = crlUtil.getCrlDistributionPoints(certificate);

        //assert
        assertNotNull(crlDistributionPoints);
        assertEquals(crlUrlList, crlDistributionPoints);
        System.out.println(crlDistributionPoints);
    }

    @Test
    public void testDownloadCRLFromLDAP() {
        final String ldapURL = "ldap://ldaprep.cert.fnmt.es/CN=CRL2506,OU=AC%20Representacion,OU=CERES,O=FNMT-RCM,C=ES?certificateRevocationList;binary?base?objectclass=cRLDistributionPoint";

        //final String ldapURL = "ldap://ldap.infonotary.com/dc=identity-ca,dc=infonotary,dc=com";

        X509CRL x509CRL = crlUtil.downloadCRLfromLDAP(ldapURL);
        Assertions.assertNotNull(x509CRL);

        System.out.println(x509CRL);
    }

//    public void test_isCertificateRevokedFromLDAP() throws Exception {
//        final String ldapURL = "ldap://ldap.sbca.telesec.de/CN=Shared%20Business%20CA%204,OU=T-Systems%20Trust%20Center,O=T-Systems%20International%20GmbH,C=DE?CertificateRevocationList";
//
//        crlUtil.ce
//    }

    @Test
    void testDownloadCRLFromLDAP_WrongUrl() {
        //ldap url contains spaces and it will fail
        final String ldapURL = "ldap://ldap.sbca.telesec.de/CN=Shared Business CA 04,OU=T-Systems Trust Center,O=T-Systems International GmbH,C=DE?CertificateRevocationList";

        Assertions.assertThrows(DomibusCertificateRevocationCheckException.class, () -> crlUtil.downloadCRLfromLDAP(ldapURL));
    }
}
