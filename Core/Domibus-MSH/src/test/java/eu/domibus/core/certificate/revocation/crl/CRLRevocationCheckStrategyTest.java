package eu.domibus.core.certificate.revocation.crl;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.certificate.revocation.DomibusCertificateRevocationCheckException;
import eu.domibus.test.common.PKIUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_CERTIFICATE_CRL_EXCLUDED_PROTOCOLS;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Created by Cosmin Baciu on 07-Jul-16.
 */
@ExtendWith(MockitoExtension.class)
public class CRLRevocationCheckStrategyTest {

    private CRLRevocationCheckStrategy crlRevocationCheckStrategy;

    @Mock
    private CRLUtil crlUtil;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomibusLocalCacheService domibusLocalCacheService;

    PKIUtil pkiUtil = new PKIUtil();

    @BeforeEach
    public void init() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        crlRevocationCheckStrategy = Mockito.spy(new CRLRevocationCheckStrategy());
        ReflectionTestUtils.setField(crlRevocationCheckStrategy, "crlUtil", crlUtil);
        ReflectionTestUtils.setField(crlRevocationCheckStrategy, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(crlRevocationCheckStrategy, "domibusLocalCacheService", domibusLocalCacheService);
    }
    @Test
    public void testIsCertificateRevoked() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        final String crlUrl1 = "http://domain1.crl";
        final List<String> crlUrlList = Collections.singletonList(crlUrl1);

        Mockito.when(crlUtil.getCrlDistributionPoints(certificate)).thenReturn(crlUrlList);
        Mockito.doReturn(false).doReturn(true)
                .when(crlRevocationCheckStrategy).isCertificateRevoked(Mockito.eq(certificate), Mockito.eq(crlUrl1));

        boolean certificateRevoked = crlRevocationCheckStrategy.isCertificateRevoked(certificate);
        assertFalse(certificateRevoked);

        certificateRevoked = crlRevocationCheckStrategy.isCertificateRevoked(certificate);
        assertTrue(certificateRevoked);
    }

    @Test
    public void testSupportedCrlDistributionPoints() {
        final String crlUrl1 = "ftp://domain1.crl";
        final String crlUrl2 = "http://domain2.crl";
        final String crlUrl3 = "file:///some/path/domain3.crl";
        final String crlUrl4 = "file:/some/path/domain4.crl";
        final String crlUrl5 = "file://some/path/domain5.crl";
        final List<String> crlDistributionPoints = Arrays.asList(crlUrl1, crlUrl2, crlUrl3, crlUrl4, crlUrl5);

        Mockito.when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_CERTIFICATE_CRL_EXCLUDED_PROTOCOLS))
                .thenReturn(Arrays.asList("ftp", "file"));

        List<String> supportedCrlDistributionPoints = crlRevocationCheckStrategy.getSupportedRevocationAccessPoints(crlDistributionPoints);
        assertThat(supportedCrlDistributionPoints, contains(crlUrl2));
        assertThat(supportedCrlDistributionPoints, not(contains(crlUrl1, crlUrl3, crlUrl4, crlUrl5)));
    }


    @Test
    public void testIsCertificateRevokedWithNotSupportedCRLURLs() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        final String crlUrl1 = "ldap2://domain1.crl";
        final String crlUrl2 = "ldap2://domain2.crl";
        final List<String> crlUrlList = Arrays.asList(crlUrl1, crlUrl2);

        Mockito.when(crlUtil.getCrlDistributionPoints(certificate)).thenReturn(crlUrlList);
        boolean certificateRevoked = crlRevocationCheckStrategy.isCertificateRevoked(certificate);
        assertFalse(certificateRevoked);
    }

    @Test
    public void testIsCertificateRevokedWithAllProtocolsExcluded() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        final String crlUrl1 = "ftp://domain1.crl"; // excluded
        final String crlUrl2 = "ldap2://domain2.crl"; // unknown
        final List<String> crlUrlList = Arrays.asList(crlUrl1, crlUrl2);

        Mockito.when(crlUtil.getCrlDistributionPoints(certificate)).thenReturn(crlUrlList);
        Mockito.when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_CERTIFICATE_CRL_EXCLUDED_PROTOCOLS))
                .thenReturn(Arrays.asList("ftp", "http"));
        boolean certificateRevoked = crlRevocationCheckStrategy.isCertificateRevoked(certificate);
        assertFalse(certificateRevoked);
    }

    @Test
    public void testIsCertificateRevokedWithEmptySupportedCrlDistributionPoints() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        final String crlUrl1 = "http://domain1.crl"; // excluded
        final String crlUrl2 = "ldap://domain2.crl"; // excluded
        final List<String> crlUrlList = Arrays.asList(crlUrl1, crlUrl2);
        Mockito.when(crlUtil.getCrlDistributionPoints(certificate)).thenReturn(crlUrlList);
        Mockito.doReturn(new ArrayList<>()).when(crlRevocationCheckStrategy).getSupportedRevocationAccessPoints(crlUrlList);
        boolean certificateRevoked = crlRevocationCheckStrategy.isCertificateRevoked(certificate);
        assertFalse(certificateRevoked, "No supported CRL distribution point found for certificate ");
    }

    @Test
    void testIsCertificateRevokedWithCRLNotDownloaded() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        final String crlUrl1 = "ftp://domain1.crl";
        final List<String> crlUrlList = Arrays.asList(crlUrl1);
        Mockito.when(crlUtil.getCrlDistributionPoints(certificate)).thenReturn(crlUrlList);
        Mockito.when(crlUtil.downloadCRL(crlUrl1, false)).thenThrow(new DomibusCertificateRevocationCheckException());
        Assertions.assertThrows(DomibusCertificateRevocationCheckException.class, () -> crlRevocationCheckStrategy.isCertificateRevoked(certificate));
    }

    @Test
    public void testIsCertificateRevokedWithSomeProtocolsExcluded() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        final String crlUrl1 = "ftp://domain1.crl";
        final String crlUrl2 = "http://domain2.crl";
        final List<String> crlUrlList = Arrays.asList(crlUrl1, crlUrl2);

        Mockito.when(crlUtil.getCrlDistributionPoints(certificate)).thenReturn(crlUrlList);
        Mockito.when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_CERTIFICATE_CRL_EXCLUDED_PROTOCOLS))
                .thenReturn(Collections.singletonList("ftp"));
        Mockito.doReturn(false).when(crlRevocationCheckStrategy).isCertificateRevoked(certificate, crlUrl2);

        crlRevocationCheckStrategy.isCertificateRevoked(certificate);

        Mockito.verify(crlRevocationCheckStrategy, Mockito.never()).isCertificateRevoked(certificate, crlUrl1);
        Mockito.verify(crlRevocationCheckStrategy, Mockito.times(1)).isCertificateRevoked(certificate, crlUrl2);
    }

    @Test
    public void testIsCertificateRevokedWhenCertificateHasNoCRLURLs() {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        final List<String> crlUrlList = new ArrayList<>();
        Mockito.when(crlUtil.getCrlDistributionPoints(certificate)).thenReturn(crlUrlList);
        boolean certificateRevoked = crlRevocationCheckStrategy.isCertificateRevoked(certificate);
        assertFalse(certificateRevoked);
    }

    @Test
    public void testIsCertificateRevokedWithCRLExtractedFromCertificate() throws Exception {
        final String crlUrlString = "file://test";
        final X509CRL x509CRL = pkiUtil.createCRL(Arrays.asList(
                new BigInteger("0400000000011E44A5E405", 16),
                new BigInteger("0400000000011E44A5E404", 16)));
        Mockito.when(crlUtil.downloadCRL(crlUrlString, false)).thenReturn(x509CRL);
        X509Certificate certificate = pkiUtil.createCertificate(new BigInteger("0400000000011E44A5E405", 16), null);
        boolean certificateRevoked = crlRevocationCheckStrategy.isCertificateRevoked(certificate, crlUrlString);
        assertTrue(certificateRevoked);
    }

    @Test
    public void resetCacheCrlProtocols() {
        crlRevocationCheckStrategy.resetAndClearCache();
        Mockito.verify(domibusLocalCacheService).clearCache(DomibusLocalCacheService.CRL_BY_CERT);
    }

    @Test
    void testIsURLSupported() {
        Mockito.when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_CERTIFICATE_CRL_EXCLUDED_PROTOCOLS))
                .thenReturn(Collections.singletonList("https"));
        assertFalse(crlRevocationCheckStrategy.isURLSupported("https://some/url"));
        assertTrue(crlRevocationCheckStrategy.isURLSupported("http://some/url"));
    }
}
