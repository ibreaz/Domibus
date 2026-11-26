package eu.domibus.core.certificate;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.core.util.SecurityProviderServiceImpl;
import org.mockito.Spy;

import com.google.common.collect.Lists;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.crypto.NoKeyStoreContentInformationException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.pki.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.api.util.DomibusStringUtil;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.generic.RepetitiveAlertConfiguration;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.certificate.revocation.AbstractCertificateRevocationCheckStrategy;
import eu.domibus.core.certificate.revocation.CertificateRevocationCheckService;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.rest.validators.FieldBlacklistValidator;
import eu.domibus.core.util.SecurityUtilImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.PKIUtil;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.Security;
import java.security.cert.*;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.function.BooleanSupplier;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Created by Cosmin Baciu on 07-Jul-16.
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "ConstantConditions", "UnusedAssignment", "JUnitMalformedDeclaration"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CertificateServiceImplTest {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(CertificateServiceImplTest.class);

    private static String TEST_CERTIFICATE_CONTENT;
    private static String TEST_CERTIFICATE_CONTENT_PEM;

    @BeforeAll
    public static void setup() throws IOException {
        String certificateFilepath = Thread.currentThread().getContextClassLoader().getResource("eu/domibus/core/certificate/certificate.pem").getPath();
        TEST_CERTIFICATE_CONTENT_PEM = FileUtils.readFileToString(new File(certificateFilepath), "UTF-8");
        TEST_CERTIFICATE_CONTENT = TEST_CERTIFICATE_CONTENT_PEM.replaceFirst("-----BEGIN CERTIFICATE-----\r?\n", "")
                .replaceFirst("\r?\n-----END CERTIFICATE-----", "");
    }

    // Existing certificate tests retain default-off provider selection.
    @Spy
    SecurityProviderService securityProviderService = new SecurityProviderServiceImpl(Mockito.mock(DomibusPropertyProvider.class));

    @InjectMocks
    CertificateServiceImpl certificateService;

    @InjectMocks
    CertificateHelper realCertificateHelper;

    @Mock
    AbstractCertificateRevocationCheckStrategy certificateRevocationCheckStrategy;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    CertificateDao certificateDao;

    @Mock
    private EventService eventService;

    @Mock
    CertificateHelper certificateHelper;

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Mock
    private PasswordDecryptionService passwordDecryptionService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    AlertConfigurationService alertConfigurationService;

    @Mock
    AuditService auditService;

    @Mock
    KeystorePersistenceService keystorePersistenceService;

    @Mock
    SecurityUtilImpl securityUtil;

    @Mock
    FieldBlacklistValidator fieldBlacklistValidator;

    @Mock
    DomibusStringUtil domibusStringUtil1;

    @Mock
    CertificateRevocationCheckService certificateRevocationCheckService;


    PKIUtil pkiUtil = new PKIUtil();

    @BeforeEach
    public void init() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
    }

    @Test
    public void testIsCertificateChainValidPathV1() throws CertificateException {

        when(certificateRevocationCheckService.isCertificateValid(any(X509Certificate.class))).thenReturn(true);

        String certStrPath1 = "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";

        final byte[] bytes = Base64.decodeBase64(certStrPath1);
        org.bouncycastle.jcajce.provider.asymmetric.x509.CertificateFactory certificateFactory = new org.bouncycastle.jcajce.provider.asymmetric.x509.CertificateFactory();
        List<? extends java.security.cert.Certificate> certificateChain = certificateFactory.engineGenerateCertPath(new ByteArrayInputStream(bytes)).getCertificates();
        LOG.info("Certificate chain: {}", certificateChain);

        Assertions.assertTrue(certificateService.isCertificateChainValid(certificateChain));
        verify(certificateRevocationCheckService, times(3)).isCertificateValid(any(X509Certificate.class));
    }


    @Test
    public void testIsCertificateChainValidPathV1Revoked() throws CertificateException {

        when(certificateRevocationCheckService.isCertificateValid(any(X509Certificate.class))).thenReturn(false);

        String certStrPath1 = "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";

        final byte[] bytes = Base64.decodeBase64(certStrPath1);
        org.bouncycastle.jcajce.provider.asymmetric.x509.CertificateFactory certificateFactory = new org.bouncycastle.jcajce.provider.asymmetric.x509.CertificateFactory();
        List<? extends java.security.cert.Certificate> certificateChain = certificateFactory.engineGenerateCertPath(new ByteArrayInputStream(bytes)).getCertificates();
        LOG.info("Certificate chain: {}", certificateChain);

        Assertions.assertFalse(certificateService.isCertificateChainValid(certificateChain));
    }

    @Test
    public void testCertificateChain() throws CertificateException {

        InputStream in = new ByteArrayInputStream(TEST_CERTIFICATE_CONTENT_PEM.getBytes());
        CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
        final java.security.cert.Certificate certificate = certFactory.generateCertificate(in);
        LOG.info("Certificate: {}", certificate);

        Assertions.assertNotNull(certificate);
    }

    @Test
    public void testIsCertificateChainValid(@Mock final KeyStore trustStore) throws Exception {
        final String receiverAlias = "red_gw";

        final X509Certificate rootCertificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final X509Certificate receiverCertificate = pkiUtil.createCertificate(BigInteger.ONE, null);

        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(new X509Certificate[]{receiverCertificate, rootCertificate})
                .when(spyService).getCertificateChain(trustStore, receiverAlias);
        doReturn(true).when(spyService).isCertificateValid(rootCertificate);
        doReturn(true).when(spyService).isCertificateValid(receiverCertificate);

        boolean certificateChainValid = spyService.isCertificateChainValid(trustStore, receiverAlias);
        assertTrue(certificateChainValid);
        verify(spyService).isCertificateValid(rootCertificate);
        verify(spyService).isCertificateValid(receiverCertificate);
    }

    @Test
    public void testIsCertificateChainValidWithNotValidCertificateRoot(@Mock final KeyStore trustStore) throws Exception {
        final String receiverAlias = "red_gw";

        final X509Certificate rootCertificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final X509Certificate receiverCertificate = pkiUtil.createCertificate(BigInteger.ONE, null);

        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(new X509Certificate[]{receiverCertificate, rootCertificate})
                .when(spyService).getCertificateChain(trustStore, receiverAlias);
        doReturn(false).when(spyService).isCertificateValid(receiverCertificate);

        boolean certificateChainValid = spyService.isCertificateChainValid(trustStore, receiverAlias);
        assertFalse(certificateChainValid);
        verify(spyService).isCertificateValid(receiverCertificate);

        verify(spyService, never()).isCertificateValid(rootCertificate);
    }

    @Test
    public void testIsCertificateValid(@Mock final X509Certificate certificate) throws CertificateNotYetValidException, CertificateExpiredException {

        when(certificateRevocationCheckService.isCertificateValid(certificate)).thenReturn(true);

        boolean certificateValid = certificateService.isCertificateValid(certificate);
        assertTrue(certificateValid);
        verify(certificate).checkValidity();
    }

    @Test
    public void testIsCertificateValidWithExpiredCertificate(@Mock final X509Certificate certificate) {

        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(false).when(spyService).checkValidity(certificate);

        boolean certificateValid = spyService.isCertificateValid(certificate);
        assertFalse(certificateValid);
    }

    @Test
    public void testCheckValidityValidWithExpiredCertificate() throws Exception {
        X509Certificate x509Certificate = pkiUtil.createCertificate(BigInteger.ONE, Date.from(LocalDate.now().minusDays(2).atStartOfDay(ZoneId.systemDefault()).toInstant()),
                Date.from(LocalDate.now().minusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()), null);
        boolean certificateValid = certificateService.checkValidity(x509Certificate);
        assertFalse(certificateValid);
    }

    @Test
    public void testCheckValidityWithNotYetValidCertificate() throws Exception {
        X509Certificate x509Certificate = pkiUtil.createCertificate(BigInteger.ONE, Date.from(LocalDate.now().plusDays(2).atStartOfDay(ZoneId.systemDefault()).toInstant()),
                Date.from(LocalDate.now().plusDays(5).atStartOfDay(ZoneId.systemDefault()).toInstant()), null);

        boolean certificateValid = certificateService.checkValidity(x509Certificate);
        assertFalse(certificateValid);
    }

    private static Enumeration<String> getStringEnumeration(String... array) {
        return new Enumeration<>() {
            final Iterator<String> a = Arrays.asList(array).iterator();

            @Override
            public boolean hasMoreElements() {
                return a.hasNext();
            }

            @Override
            public String nextElement() {
                return a.next();
            }
        };
    }

    private static java.security.Principal principalNamed(String name) {
        java.security.Principal principal = mock(java.security.Principal.class);
        lenient().when(principal.getName()).thenReturn(name);
        return principal;
    }

    @Test
    public void testGetTrustStoreEntries(@Mock final KeyStore trustStore,
            @Mock final X509Certificate blueCertificate,
            @Mock final X509Certificate redCertificate) throws Exception {
        final Date validFrom = Date.from(ZonedDateTime.now(ZoneOffset.UTC).toInstant());
        final Date validUntil = Date.from(ZonedDateTime.now(ZoneOffset.UTC).plusDays(10).toInstant());
        Enumeration<String> aliasEnum = getStringEnumeration("blue_gw", "red_gw");
        byte[] encoded = pkiUtil.createCertificate(BigInteger.ONE, null).getEncoded();
        java.security.Principal blueDn = principalNamed("C=BE,O=eDelivery,CN=blue_gw");
        java.security.Principal redDn = principalNamed("C=BE,O=eDelivery,CN=red_gw");
        when(trustStore.aliases()).thenReturn(aliasEnum);
        when(blueCertificate.getSubjectDN()).thenReturn(blueDn);
        when(blueCertificate.getIssuerDN()).thenReturn(blueDn);
        when(blueCertificate.getNotBefore()).thenReturn(validFrom);
        when(blueCertificate.getNotAfter()).thenReturn(validUntil);
        when(blueCertificate.getEncoded()).thenReturn(encoded);
        when(redCertificate.getSubjectDN()).thenReturn(redDn);
        when(redCertificate.getIssuerDN()).thenReturn(redDn);
        when(redCertificate.getNotBefore()).thenReturn(validFrom);
        when(redCertificate.getNotAfter()).thenReturn(validUntil);
        when(redCertificate.getEncoded()).thenReturn(encoded);
        when(trustStore.getCertificate("blue_gw")).thenReturn(blueCertificate);
        when(trustStore.getCertificate("red_gw")).thenReturn(redCertificate);
        final List<StoreEntry> trustStoreEntries = certificateService.getStoreEntries(trustStore);
        assertEquals(2, trustStoreEntries.size());

        StoreEntry trustStoreEntry = trustStoreEntries.getFirst();
        assertEquals("blue_gw", trustStoreEntry.getName());
        assertEquals("C=BE,O=eDelivery,CN=blue_gw", trustStoreEntry.getSubject());
        assertEquals("C=BE,O=eDelivery,CN=blue_gw", trustStoreEntry.getIssuer());
        assertEquals(0, validFrom.compareTo(trustStoreEntry.getValidFrom()));
        assertEquals(0, validUntil.compareTo(trustStoreEntry.getValidUntil()));

        trustStoreEntry = trustStoreEntries.get(1);
        assertEquals("red_gw", trustStoreEntry.getName());
        assertEquals("C=BE,O=eDelivery,CN=red_gw", trustStoreEntry.getSubject());
        assertEquals("C=BE,O=eDelivery,CN=red_gw", trustStoreEntry.getIssuer());
        assertEquals(0, validFrom.compareTo(trustStoreEntry.getValidFrom()));
        assertEquals(0, validUntil.compareTo(trustStoreEntry.getValidUntil()));
    }


    @Test
    public void testGetTrustStoreEntriesWithKeyStoreException(@Mock final KeyStore trustStore) throws KeyStoreException {
        when(trustStore.aliases()).thenThrow(new KeyStoreException());
        assertEquals(0, certificateService.getStoreEntries(trustStore).size());
    }

    @Test
    public void saveCertificateAndLogRevocation(@Mock KeyStore keyStore, @Mock KeyStore trustStore) {

        CertificateServiceImpl spyService = spy(certificateService);
        doNothing().when(spyService).saveCertificateData(eq(trustStore), eq(keyStore), any(BooleanSupplier.class));
        doNothing().when(spyService).logCertificateRevocationWarning(any(BooleanSupplier.class));

        spyService.saveCertificateAndLogRevocation(trustStore, keyStore, () -> false);

        verify(spyService).saveCertificateData(eq(trustStore), eq(keyStore), any(BooleanSupplier.class));
        verify(spyService).logCertificateRevocationWarning(any(BooleanSupplier.class));
    }

    @Test
    public void saveCertificateData(@Mock KeyStore keyStore, @Mock KeyStore trustStore) {
        final Certificate cert1 = new Certificate();
        final Certificate cert2 = new Certificate();
        final List<Certificate> certificates = Lists.newArrayList(cert1, cert2);
        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(certificates).when(spyService).groupAllKeystoreCertificates(trustStore, keyStore);

        spyService.saveCertificateData(trustStore, keyStore, () -> false);

        verify(certificateDao).removeUnusedCertificates(certificates);
        verify(certificateDao, times(2)).saveOrUpdate(any(Certificate.class));
    }

    @Test
    public void logCertificateRevocationWarning() {
        final Certificate soonRevokedCertificate = new Certificate();
        final Date now = new Date();
        final String soonRevokedAlias = "Cert1";
        soonRevokedCertificate.setNotAfter(now);
        soonRevokedCertificate.setAlias(soonRevokedAlias);
        soonRevokedCertificate.setCertificateType(CertificateType.PRIVATE);
        final List<Certificate> unNotifiedSoonRevokedCertificates = Lists.newArrayList(soonRevokedCertificate);

        final String revokedAlias = "Cert2";
        final Certificate revokedCertificate = new Certificate();
        revokedCertificate.setNotAfter(now);
        revokedCertificate.setAlias(revokedAlias);
        revokedCertificate.setCertificateType(CertificateType.PUBLIC);
        final List<Certificate> unNotifiedRevokedCertificates = Lists.newArrayList(revokedCertificate);
        when(certificateDao.getUnNotifiedSoonRevoked()).thenReturn(unNotifiedSoonRevokedCertificates);
        when(certificateDao.getUnNotifiedRevoked()).thenReturn(unNotifiedRevokedCertificates);
        certificateService.logCertificateRevocationWarning(() -> false);

        // the security warn/error logging cannot be verified: CertificateServiceImpl holds its logger
        // in a private static final field, which Mockito cannot replace
        verify(certificateDao).updateRevocation(soonRevokedCertificate);
        verify(certificateDao).updateRevocation(revokedCertificate);
    }

    @Test
    public void retrieveCertificates(@Mock final KeyStore keyStore, @Mock final KeyStore trustStore) {

        Certificate certificate = new Certificate();
        certificate.setNotAfter(new Date());
        final List<Certificate> trustStoreCertificates = Lists.newArrayList(certificate);
        certificate = new Certificate();
        certificate.setNotAfter(new Date());
        final List<Certificate> keyStoreCertificates = Lists.newArrayList(certificate);
        when(domibusPropertyProvider.getIntegerProperty(CertificateServiceImpl.REVOCATION_TRIGGER_OFFSET_PROPERTY)).thenReturn(15);
        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(trustStoreCertificates).when(spyService).extractCertificateFromKeyStore(trustStore);
        doReturn(keyStoreCertificates).when(spyService).extractCertificateFromKeyStore(keyStore);

        List<Certificate> certificates = spyService.groupAllKeystoreCertificates(trustStore, keyStore);
        assertEquals(CertificateType.PUBLIC, certificates.getFirst().getCertificateType());
        assertEquals(CertificateType.PRIVATE, certificates.get(1).getCertificateType());
        verify(domibusPropertyProvider, times(2)).getIntegerProperty(CertificateServiceImpl.REVOCATION_TRIGGER_OFFSET_PROPERTY);

    }

    @Test
    public void updateCertificateStatus() {

        when(domibusPropertyProvider.getIntegerProperty(CertificateServiceImpl.REVOCATION_TRIGGER_OFFSET_PROPERTY)).thenReturn(15);

        Date now = new Date();

        Calendar c = Calendar.getInstance();
        c.setTime(now);
        c.add(Calendar.DATE, 16);
        CertificateStatus certificateStatus = certificateService.getCertificateStatus(c.getTime());
        assertEquals(CertificateStatus.OK, certificateStatus);

        c = Calendar.getInstance();
        c.setTime(now);
        c.add(Calendar.DATE, 14);
        certificateStatus = certificateService.getCertificateStatus(c.getTime());
        assertEquals(CertificateStatus.SOON_REVOKED, certificateStatus);

        c = Calendar.getInstance();
        c.setTime(now);
        c.add(Calendar.DATE, -1);
        certificateStatus = certificateService.getCertificateStatus(c.getTime());
        assertEquals(CertificateStatus.REVOKED, certificateStatus);
    }


    @Test
    public void extractCertificateFromKeyStore(@Mock final KeyStore keyStore,
            @Mock final X509Certificate x509Certificate) throws KeyStoreException, ParseException {
        final String keystoreAlias = "keystoreAlias";
        SimpleDateFormat format = new SimpleDateFormat("yyyy/MM/dd");
        final Date notBefore = format.parse("2017/02/20");
        final Date notAfter = format.parse("2017/04/20");

        Enumeration<String> aliases = getStringEnumeration(keystoreAlias);

        when(keyStore.aliases()).thenReturn(aliases);

        when(keyStore.getCertificate(keystoreAlias)).thenReturn(x509Certificate);

        when(x509Certificate.getNotBefore()).thenReturn(notBefore);

        when(x509Certificate.getNotAfter()).thenReturn(notAfter);

        List<Certificate> certificates = certificateService.extractCertificateFromKeyStore(keyStore);
        assertEquals(1, certificates.size());
        assertEquals(certificates.getFirst().getNotBefore(), notBefore);
        assertEquals(certificates.getFirst().getNotAfter(), notAfter);
    }

    @Test
    public void sendCertificateImminentExpirationAlerts(final @Mock RepetitiveAlertConfiguration imminentExpirationCertificateConfiguration, @Mock final Certificate certificate) throws ParseException {

        SimpleDateFormat parser = new SimpleDateFormat("dd/MM/yyy HH:mm:ss");
        Date notAfter = parser.parse("23/10/1977 00:00:00");
        final int imminentExpirationDelay = 10;
        final int imminentExpirationFrequency = 14;
        final String alias = "blue_gw";
        final Date today = Date.from(ZonedDateTime.now(ZoneOffset.UTC).withHour(0).withMinute(0).withSecond(0).withNano(0).toInstant());
        final Date maxDate = Date.from(ZonedDateTime.now(ZoneOffset.UTC).plusDays(imminentExpirationDelay).toInstant());
        final Date notificationDate = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(imminentExpirationFrequency).toInstant());
        List<Certificate> certificates = new ArrayList<>();
        certificates.add(certificate);
        when(alertConfigurationService.getConfiguration(AlertType.CERT_IMMINENT_EXPIRATION)).thenReturn(imminentExpirationCertificateConfiguration);
        when(imminentExpirationCertificateConfiguration.isActive()).thenReturn(true);
        when(imminentExpirationCertificateConfiguration.getDelay()).thenReturn(imminentExpirationDelay);
        when(imminentExpirationCertificateConfiguration.getFrequency()).thenReturn(imminentExpirationFrequency);
        when(certificateDao.findImminentExpirationToNotifyAsAlert(
                ArgumentMatchers.argThat(d -> !d.before(notificationDate)),
                eq(today),
                ArgumentMatchers.argThat(d -> !d.before(maxDate)))).thenReturn(certificates);
        when(certificate.getAlias()).thenReturn(alias);
        when(certificate.getNotAfter()).thenReturn(notAfter);

        certificateService.sendCertificateImminentExpirationAlerts(() -> false);

        InOrder inOrder = inOrder(certificateDao, eventService);
        inOrder.verify(certificateDao).saveOrUpdate(certificates.getFirst());
        inOrder.verify(eventService).enqueueImminentCertificateExpirationEvent(alias, notAfter);
    }

    @Test
    public void sendCertificateExpiredAlerts(final @Mock RepetitiveAlertConfiguration expiredCertificateConfiguration,
            @Mock final Certificate certificate) throws ParseException {

        SimpleDateFormat parser = new SimpleDateFormat("dd/MM/yyy HH:mm:ss");
        Date notAfter = parser.parse("23/10/1977 00:00:00");
        final int revokedDuration = 10;
        final int revokedFrequency = 14;
        final String alias = "blue_gw";
        Date endNotification = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(revokedDuration).toInstant());
        Date notificationDate = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(revokedFrequency).toInstant());
        List<Certificate> certificates = new ArrayList<>();
        certificates.add(certificate);
        when(alertConfigurationService.getConfiguration(AlertType.CERT_EXPIRED)).thenReturn(expiredCertificateConfiguration);
        when(expiredCertificateConfiguration.isActive()).thenReturn(true);
        when(expiredCertificateConfiguration.getDelay()).thenReturn(revokedDuration);
        when(expiredCertificateConfiguration.getFrequency()).thenReturn(revokedFrequency);
        when(certificateDao.findExpiredToNotifyAsAlert(
                ArgumentMatchers.argThat(d -> !d.before(notificationDate)),
                ArgumentMatchers.argThat(d -> !d.before(endNotification)))).thenReturn(certificates);
        when(certificate.getAlias()).thenReturn(alias);
        when(certificate.getNotAfter()).thenReturn(notAfter);

        certificateService.sendCertificateExpiredAlerts(() -> false);

        InOrder inOrder = inOrder(certificateDao, eventService);
        inOrder.verify(certificateDao).saveOrUpdate(certificates.getFirst());
        inOrder.verify(eventService).enqueueCertificateExpiredEvent(alias, notAfter);
    }

    @Test
    public void sendCertificateExpiredAlertsModuleInactive(@Mock RepetitiveAlertConfiguration repetitiveAlertConfiguration) {
        when(alertConfigurationService.getConfiguration(AlertType.CERT_EXPIRED)).thenReturn(repetitiveAlertConfiguration);
        when(repetitiveAlertConfiguration.isActive()).thenReturn(false);
        certificateService.sendCertificateExpiredAlerts(() -> false);
    }

    @Test
    public void sendCertificateImminentExpirationAlertsModuleInactive(@Mock RepetitiveAlertConfiguration imminentExpirationCertificateModuleConfiguration) {
        when(alertConfigurationService.getConfiguration(AlertType.CERT_IMMINENT_EXPIRATION)).thenReturn(imminentExpirationCertificateModuleConfiguration);
        when(imminentExpirationCertificateModuleConfiguration.isActive()).thenReturn(false);
        certificateService.sendCertificateImminentExpirationAlerts(() -> false);
    }

    @Test
    public void testPemFormatCertificateContent() {
        boolean result = this.certificateService.isPemFormat(TEST_CERTIFICATE_CONTENT_PEM);
        assertTrue(result);

        byte[] binaryCert = TEST_CERTIFICATE_CONTENT.getBytes();
        boolean nonPemResult = this.certificateService.isPemFormat(Arrays.toString(binaryCert));
        assertFalse(nonPemResult);
    }

    @Test
    public void testLoadCertificateFromString() {
        String certStr = TEST_CERTIFICATE_CONTENT_PEM;

        X509Certificate cert = this.certificateService.loadCertificate(certStr);
        Assertions.assertNotNull(cert);

        String certStr2 = java.util.Base64.getMimeEncoder().encodeToString(certStr.getBytes());
        X509Certificate cert2 = this.certificateService.loadCertificate(certStr2);
        Assertions.assertNotNull(cert2);

        X509Certificate cert3 = this.certificateService.loadCertificate(TEST_CERTIFICATE_CONTENT);
        Assertions.assertNotNull(cert3);

        Assertions.assertEquals(cert.toString(), cert2.toString());
        Assertions.assertEquals(cert.toString(), cert3.toString());
    }

    @Test
    public void testConvertCertificateContent() {
        String subject = "OU=DEV, O=DIGIT, EMAILADDRESS=uumds@uumds.eu, C=BE, ST=Belgium, CN=UUMDS tests client certificate VALID";
        String fingerprint = "6bdfa1594a8b6ce48fe44ff6bb1989af7f3abd26c635ca304e8ee9036dfb36d7";

        StoreEntry entry = this.certificateService.convertCertificateContent(TEST_CERTIFICATE_CONTENT_PEM);
        Assertions.assertEquals(subject, entry.getSubject());
        Assertions.assertEquals(fingerprint, entry.getFingerprints());
    }

    @Test
    void serializeCertificateChainIntoPemFormatTest(@Mock java.security.cert.Certificate certificate) {
        List<java.security.cert.Certificate> certificates = new ArrayList<>();
        certificates.add(certificate);

        Assertions.assertThrows(DomibusCertificateException.class, () -> certificateService.serializeCertificateChainIntoPemFormat(certificates));
    }

    @Test
    public void throwsExceptionWhenFailingToRemoveExistingCertificateFromTheTrustStore(@Mock KeystorePersistenceInfo persistenceInfo,
            @Mock KeyStore trustStore) throws KeyStoreException {

        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(trustStore).when(spyService).getStore(persistenceInfo);
        when(trustStore.containsAlias("alias")).thenReturn(true);
        when(trustStore.aliases()).thenReturn(getStringEnumeration());
        doThrow(new KeyStoreException()).when(trustStore).deleteEntry("alias");

        // When
        Assertions.assertThrows(ConfigurationException.class, () -> spyService.removeEntry(persistenceInfo, "alias"));
    }

    @Test
    public void persistsTheTrustStoreAfterRemovingCertificate(@Mock KeyStore store,
            @Mock KeystorePersistenceInfo persistenceInfo) {

        final String alias = "alias";

        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(store).when(spyService).getStore(persistenceInfo);
        doReturn(true).when(spyService).doRemoveEntry(store, alias);

        spyService.removeEntry(persistenceInfo, alias);
        verify(keystorePersistenceService).saveStore(store, persistenceInfo);
    }

    @Test
    public void doesNotPersistTheTrustStoreWhenRemovingCertificateThatDoesNotAlterItsContent(@Mock KeyStore store,
            @Mock KeystorePersistenceInfo persistenceInfo) {

        final String alias = "alias";

        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(store).when(spyService).getStore(persistenceInfo);
        doReturn(false).when(spyService).doRemoveEntry(store, alias);

        spyService.removeEntry(persistenceInfo, alias);
        verify(keystorePersistenceService, never()).saveStore(store, persistenceInfo);
    }

    @Test
    public void throwsExceptionWhenFailingToOverwriteExistingCertificateIntoTheTrustStore(@Mock KeyStore trustStore) throws Exception {
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);

        when(trustStore.containsAlias("alias")).thenReturn(true);
        when(trustStore.aliases()).thenReturn(getStringEnumeration());
        doThrow(new KeyStoreException()).when(trustStore).deleteEntry("alias");

        // When
        Assertions.assertThrows(ConfigurationException.class,
                () -> certificateService.doAddCertificate(trustStore, certificate, "alias", true));
    }


    @Disabled
    @Test
    public void throwsExceptionWhenFailingToLoadTheCurrentTrustStore_NoSuchAlgorithmException(@Mock KeyStoreContentInfo storeInfo,
            @Mock KeystorePersistenceInfo persistenceInfo,
            @Mock KeyStore store) {

        when(certificateService.getStore(persistenceInfo)).thenReturn(store);

        when(certificateService.loadStore(storeInfo)).thenThrow(new CryptoException(""));

        // When
        Assertions.assertThrows(CryptoException.class, () -> certificateService.replaceStore(storeInfo, persistenceInfo, true));
        verify(auditService, never()).addStoreReplacedAudit(anyString());
    }

    @Disabled
    @Test
    public void throwsExceptionWhenFailingToPersistTheCurrentTrustStore_CertificateException(@Mock KeyStoreContentInfo storeInfo,
            @Mock KeystorePersistenceInfo persistenceInfo,
            @Mock KeyStore store) {

        when(certificateService.getStore(persistenceInfo)).thenReturn(store);

        when(certificateService.loadStore(storeInfo)).thenThrow(new CryptoException(""));

        // When
        CryptoException cryptoException = assertThrows(CryptoException.class, () -> certificateService.replaceStore(storeInfo, persistenceInfo, true));
        assertThat(cryptoException.getMessage(), containsString("Could not replace store"));
        verify(auditService, never()).addStoreReplacedAudit(anyString());
    }

    @Test
    public void doesNotPersistTheTrustStoreWhenAddingCertificateThatDoesNotAlterItsContent(@Mock CertificateEntry certificateEntry,
            @Mock KeyStore store,
            @Mock KeystorePersistenceInfo persistenceInfo) {

        List<CertificateEntry> certificates = Collections.singletonList(certificateEntry);

        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(store).when(spyService).getStore(persistenceInfo);
        doReturn(false).when(spyService).doAddCertificate(eq(store), any(), any(), eq(false));

        spyService.doAddCertificatesAndSave(persistenceInfo, certificates, false);
        verify(keystorePersistenceService, never()).saveStore(store, persistenceInfo);

    }

    @Test
    public void overwritesTrustedCertificateWhenAddingExistingCertificateIntoTheTrustStoreWithIntentionOfOverwritingIt(@Mock KeyStore trustStore) throws Exception {
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final String alias = "alias";
        when(trustStore.containsAlias(alias)).thenReturn(true);
        when(trustStore.aliases()).thenReturn(getStringEnumeration());

        // When
        boolean result = certificateService.doAddCertificate(trustStore, certificate, alias, true);

        // Then
        Assertions.assertTrue(result, "Should have returned true when adding an existing certificate to the trust store with the intention of overwriting it");
        verify(trustStore).deleteEntry(alias);
        verify(trustStore).setCertificateEntry(alias, certificate);
    }

    @Test
    public void overwritesTrustedCertificateWhenAddingExistingCertificateIntoTheTrustStoreAndItIsIdentical(@Mock KeyStore trustStore) throws Exception {
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final String alias = "alias";
        when(trustStore.containsAlias(alias)).thenReturn(true);
        when(trustStore.aliases()).thenReturn(getStringEnumeration());

        // When
        boolean result = certificateService.doAddCertificate(trustStore, certificate, alias, true);

        // Then
        Assertions.assertTrue(result, "Should have returned true when adding an existing certificate to the trust store with the intention of overwriting it");
        verify(certificateHelper, never()).containsAndIdentical(any(KeyStore.class), anyString(), any(X509Certificate.class));

        verify(trustStore).deleteEntry(alias);
        verify(trustStore).setCertificateEntry(alias, certificate);
    }

    @Test
    public void insertsTrustedCertificateWhenAddingNonExistingCertificateIntoTheTrustStore(@Mock KeyStore trustStore) throws Exception {
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final String alias = "alias";
        when(trustStore.containsAlias(alias)).thenReturn(false);
        when(trustStore.aliases()).thenReturn(getStringEnumeration());

        // When
        boolean result = certificateService.doAddCertificate(trustStore, certificate, alias, true);

        // Then
        Assertions.assertTrue(result, "Should have returned true when adding a non-existing certificate to the trust store");
        verify(trustStore, never()).deleteEntry(alias);
        verify(trustStore).setCertificateEntry(alias, certificate);
    }

    @Test
    public void throwsExceptionWhenFailingToStoreTrustedCertificateIntoTheTrustStore(@Mock KeyStore trustStore) throws Exception {
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);

        when(trustStore.containsAlias("alias")).thenReturn(false);
        when(trustStore.aliases()).thenReturn(getStringEnumeration());
        doThrow(new KeyStoreException()).when(trustStore).setCertificateEntry("alias", certificate);

        // When
        Assertions.assertThrows(ConfigurationException.class,
                () -> certificateService.doAddCertificate(trustStore, certificate, "alias", true));
    }

    @Test
    public void throwsExceptionWhenRemovingCertificateFromTheTrustStoreButFailingToCheckThePresenceOfItsAlias(@Mock KeyStore trustStore) throws KeyStoreException {
        when(trustStore.containsAlias("alias")).thenThrow(new KeyStoreException());

        // When
        CryptoException cryptoException = assertThrows(CryptoException.class, () -> certificateService.doRemoveEntry(trustStore, "alias"));
        assertThat(cryptoException.getMessage(), containsString("Error while trying to check if the store contains alias alias"));
    }

    @Test
    public void doesNothingWhenRemovingNonExistingCertificateFromTheTrustStore(@Mock KeyStore trustStore) throws KeyStoreException {

        when(trustStore.containsAlias("alias")).thenReturn(false);

        // When
        boolean result = certificateService.doRemoveEntry(trustStore, "alias");

        // Then
        Assertions.assertFalse(result, "Should have returned false when removing a non-existing certificate from the trust store");
    }

    @Test
    public void removesTrustedCertificateWhenRemovingExistingCertificateFromTheTrustStore(@Mock KeyStore trustStore) throws KeyStoreException {

        when(trustStore.containsAlias("alias")).thenReturn(true);

        // When
        boolean result = certificateService.doRemoveEntry(trustStore, "alias");

        // Then
        Assertions.assertTrue(result, "Should have returned true when removing an existing certificate from the trust store");
        verify(trustStore).deleteEntry("alias");
    }

    @Test
    public void throwsExceptionWhenAddingCertificateIntoTheTrustStoreButFailingToCheckThePresenceOfItsAlias(@Mock X509Certificate certificate,
            @Mock KeyStore trustStore) throws KeyStoreException {

        when(trustStore.containsAlias("alias")).thenThrow(new KeyStoreException());

        // When
        CryptoException cryptoException = assertThrows(CryptoException.class,
                () -> certificateService.doAddCertificate(trustStore, certificate, "alias", true));
        assertThat(cryptoException.getMessage(), containsString("Error while trying to check if the store contains alias alias"));
    }

    @Test
    public void returnsFalseWhenAddingExistingCertificateIntoTheTrustStoreWithoutIntentionOfOverwritingIt(@Mock X509Certificate certificate,
            @Mock KeyStore trustStore) throws KeyStoreException {

        when(trustStore.containsAlias("alias")).thenReturn(true);

        // When
        boolean result = certificateService.doAddCertificate(trustStore, certificate, "alias", false);

        // Then
        Assertions.assertFalse(result, "Should have returned false when adding an existing certificate to the trust store without the intention of overwriting it");
    }

    @Test
    void loadStore_throwsExceptionWhenNoKeystoreContentInformationAvailable() {
        Assertions.assertThrows(NoKeyStoreContentInformationException.class, () -> certificateService.loadStore(null));
    }

    @Test
    public void doAddCertificates(@Mock KeyStore store, @Mock KeystorePersistenceInfo persistenceInfo,
            @Mock CertificateEntry cert1, @Mock CertificateEntry cert2) {
        List<CertificateEntry> certificates = Arrays.asList(cert1, cert2);
        boolean overwrite = true;
        when(cert1.getAlias()).thenReturn("alias1");
        when(cert2.getAlias()).thenReturn("alias2");
        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(store).when(spyService).getStore(persistenceInfo);
        doReturn(true).when(spyService).doAddCertificate(eq(store), any(), anyString(), eq(overwrite));

        boolean added = spyService.doAddCertificatesAndSave(persistenceInfo, certificates, overwrite);

        assertTrue(added);
        verify(keystorePersistenceService).saveStore(store, persistenceInfo);
        verify(keystorePersistenceService).saveStore(store, persistenceInfo);
    }

    @Test
    public void doAddCertificatesNotAdded(@Mock KeyStore store, @Mock KeystorePersistenceInfo persistenceInfo,
            @Mock CertificateEntry cert1, @Mock CertificateEntry cert2) {
        List<CertificateEntry> certificates = Arrays.asList(cert1, cert2);
        boolean overwrite = true;
        when(cert1.getAlias()).thenReturn("alias1");
        when(cert2.getAlias()).thenReturn("alias2");
        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(store).when(spyService).getStore(persistenceInfo);
        doReturn(false).when(spyService).doAddCertificate(eq(store), any(), anyString(), eq(overwrite));

        boolean added = spyService.doAddCertificatesAndSave(persistenceInfo, certificates, overwrite);

        assertFalse(added);
        verify(keystorePersistenceService, never()).saveStore(store, persistenceInfo);
    }

    @Test
    public void doRemoveCertificates(@Mock KeyStore store, @Mock KeystorePersistenceInfo persistenceInfo) {
        final String alias1 = "alias1";
        final String alias2 = "alias2";
        List<String> certificates = Arrays.asList(alias1, alias2);
        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(store).when(spyService).getStore(persistenceInfo);
        doReturn(true).when(spyService).doRemoveEntry(eq(store), anyString());

        boolean removed = spyService.doRemoveEntriesAndPersist(persistenceInfo, certificates);

        assertTrue(removed);
        verify(keystorePersistenceService).saveStore(store, persistenceInfo);
        verify(keystorePersistenceService).saveStore(store, persistenceInfo);
    }

    @Test
    public void doRemoveCertificatesNotRemoved(@Mock KeyStore store, @Mock KeystorePersistenceInfo persistenceInfo) {

        final String alias1 = "alias1";
        final String alias2 = "alias2";
        List<String> certificates = Arrays.asList(alias1, alias2);
        CertificateServiceImpl spyService = spy(certificateService);
        doReturn(store).when(spyService).getStore(persistenceInfo);
        doReturn(false).when(spyService).doRemoveEntry(eq(store), anyString());

        boolean removed = spyService.doRemoveEntriesAndPersist(persistenceInfo, certificates);

        assertFalse(removed);
        verify(keystorePersistenceService, never()).saveStore(store, persistenceInfo);
    }

    @Test
    public void testGetCertificatePolicyIdentifiers() throws Exception {
        String id1 = "1.3.6.1.4.1.7879.13.25";
        String id2 = "0.4.0.2042.1.1";
        X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null, Arrays.asList(id1, id2));
        List<String> list = certificateService.getCertificatePolicyIdentifiers(certificate);

        assertEquals(2, list.size());
        assertEquals(id1, list.getFirst());
        assertEquals(id2, list.get(1));
    }

    @Test
    public void testGetCertificatePolicyIdentifiersWithNoPolicyExtension() throws Exception {
        X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null, null);
        List<String> list = certificateService.getCertificatePolicyIdentifiers(certificate);

        assertEquals(0, list.size());
    }

    @Test
    void testCopyStoreContent() throws Exception {
        String storePassword = "test123";

        try (InputStream inputStream = this.getClass().getClassLoader().getResourceAsStream("keystores/mixed.p12")) {
            byte[] contentBytes = inputStream.readAllBytes();
            KeyStoreContentInfo storeInfo = realCertificateHelper.createStoreContentInfo("srcStore", "mixed.p12", contentBytes, storePassword, false);
            KeyStore srcStore = certificateService.loadStore(storeInfo);

            KeyStore destStore = realCertificateHelper.getNewKeystore("PKCS12");
            certificateService.copyStoreContent(srcStore, destStore, storePassword, Collections::emptyList, storePassword);
            Assertions.assertEquals(2, Collections.list(destStore.aliases()).size());
        }
    }

    @Test
    void replaceStore_copyingAKeyHavingItsOwnPassword_keepsItsPassword(@Mock KeyStoreContentInfo storeInfo,
                                                                        @Mock KeystorePersistenceInfo persistenceInfo) throws Exception {
        // given
        KeyStore uploadedStore = createJksStore(Map.of("blue_gw_rsa_sign", "test123", "blue_gw_rsa_decrypt", "123456"));
        KeyStore destStore = createJksStore(Collections.emptyMap());
        when(storeInfo.getType()).thenReturn("jks");
        when(storeInfo.loadKeyStore()).thenReturn(uploadedStore);
        when(storeInfo.getFileName()).thenReturn("gateway_keystore_secProf_difPass.jks");
        when(storeInfo.getPassword()).thenReturn("test123");
        when(storeInfo.getPrivateKeyPasswordProvider()).thenReturn(() -> List.of("123456"));
        when(persistenceInfo.getFileLocation()).thenReturn("/data/domibus/keystores/gateway_keystore.jks");
        when(persistenceInfo.getType()).thenReturn("jks");
        when(persistenceInfo.getKeyEntryPassword()).thenReturn("test123");
        when(certificateHelper.getNewKeystore("jks")).thenReturn(destStore);
        when(domibusStringUtil1.isValidString(anyString())).thenReturn(true);

        // when
        certificateService.replaceStore(storeInfo, persistenceInfo, false);

        // then
        verify(keystorePersistenceService).saveStore(destStore, persistenceInfo);
        assertNotNull(destStore.getKey("blue_gw_rsa_sign", "test123".toCharArray()));
        assertNotNull(destStore.getKey("blue_gw_rsa_decrypt", "123456".toCharArray()));
    }

    @Test
    void copyKeyEntries_keyHavingItsOwnPassword_keepsItsPassword() throws Exception {
        // given
        KeyStore srcStore = createJksStore(Map.of("blue_gw_rsa_decrypt", "123456"));
        KeyStore destStore = createJksStore(Collections.emptyMap());

        // when
        certificateService.copyKeyEntries(srcStore, destStore, "test123", () -> List.of("wrongPassword", "123456"), "test123", "blue_gw_rsa_decrypt");

        // then
        assertNotNull(destStore.getKey("blue_gw_rsa_decrypt", "123456".toCharArray()));
    }

    @Test
    void copyKeyEntries_keyHavingItsOwnPasswordWithoutConfiguredPasswords_failsSayingThereAreNoPasswordsToTry() throws Exception {
        // given
        KeyStore srcStore = createJksStore(Map.of("blue_gw_rsa_decrypt", "123456"));
        KeyStore destStore = createJksStore(Collections.emptyMap());

        // when
        DomibusCertificateException exception = assertThrows(DomibusCertificateException.class,
                () -> certificateService.copyKeyEntries(srcStore, destStore, "test123", Collections::emptyList, "test123", "blue_gw_rsa_decrypt"));

        // then
        assertThat(exception.getCause().getMessage(), containsString("[blue_gw_rsa_decrypt] with the store password and there are no configured private key passwords to try"));
    }

    private KeyStore createJksStore(Map<String, String> keyPasswords) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("JKS");
        keyStore.load(null, null);
        for (Map.Entry<String, String> keyPassword : keyPasswords.entrySet()) {
            KeyPair keyPair = PKIUtil.generateKeyPair();
            X509Certificate certificate = pkiUtil.createCertificateWithSubject(BigInteger.ONE, "CN=" + keyPassword.getKey(),
                    new Date(), new Date(System.currentTimeMillis() + 86400000L), keyPair);
            keyStore.setKeyEntry(keyPassword.getKey(), keyPair.getPrivate(), keyPassword.getValue().toCharArray(), new java.security.cert.Certificate[]{certificate});
        }
        return keyStore;
    }
}
