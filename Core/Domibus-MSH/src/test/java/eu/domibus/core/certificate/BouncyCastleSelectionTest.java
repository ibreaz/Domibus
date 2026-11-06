package eu.domibus.core.certificate;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.earchive.DomibusEArchiveException;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.api.util.EncryptionUtil;
import eu.domibus.core.earchive.eark.FileSystemEArchivePersistence;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DomibusCertificateValidator;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DomibusSmpExtensions;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import eu.domibus.core.property.PrimitivePropertyTypesManager;
import eu.domibus.core.property.PropertyProviderDispatcher;
import eu.domibus.core.property.PropertyProviderHelper;
import eu.domibus.core.property.encryption.PasswordDecryptionServiceImpl;
import eu.domibus.core.rest.validators.FieldBlacklistValidator;
import eu.domibus.core.security.configuration.SecurityBaseConfiguration;
import eu.domibus.core.util.DomibusEncryptionException;
import eu.domibus.core.util.EncryptionUtilImpl;
import eu.domibus.core.util.SecurityProviderServiceImpl;
import eu.domibus.core.util.SecurityUtilImpl;
import eu.europa.ec.dynamicdiscovery.core.extension.IExtension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.AbstractServiceMetadataReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis10.OasisSMP10Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis20.OasisSMP20Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.peppol.PeppolSMPExtension;
import eu.europa.ec.dynamicdiscovery.model.SMPServiceMetadata;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.xml.namespace.QName;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.CertPathValidator;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Centralizes BC-at-position-8 coverage for Domibus operations and restores the provider list after each test.
 * Isolated execution prevents these temporary JVM-wide changes from overlapping other Jupiter tests.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Isolated
public class BouncyCastleSelectionTest {
    private static final String PASSWORD = "test123";

    private static Properties defaultProperties;

    private static PrivateKey privateKey;

    private static X509Certificate rootCertificate;

    private static X509Certificate leafCertificate;

    private Provider[] originalProviders;

    private Provider[] providersAtEight;

    private CertificateOperations certificates;

    private AnnotationConfigApplicationContext context;

    private SecurityProviderService securityProviderService;

    /** Loads Domibus defaults and creates certificate fixtures without changing registered providers. */
    @BeforeAll
    public static void certificates() throws Exception {
        defaultProperties = new Properties();
        try (InputStream input = BouncyCastleSelectionTest.class.getResourceAsStream("/config/domibus-default.properties")) {
            assertNotNull(input);
            defaultProperties.load(input);
        }
        // Reuse the existing test key; only the certificate validity window is generated here.
        KeyStore fixture = KeyStore.getInstance("PKCS12");
        try (InputStream input = BouncyCastleSelectionTest.class.getResourceAsStream(
                "/eu/domibus/core/security/testauthkeystore.p12")) {
            assertNotNull(input);
            fixture.load(input, PASSWORD.toCharArray());
        }
        String alias = Collections.list(fixture.aliases()).stream()
                .filter(a -> {
                    try {
                        return fixture.isKeyEntry(a);
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                }).findFirst().get();
        privateKey = (PrivateKey) fixture.getKey(alias, PASSWORD.toCharArray());
        Provider bc = new BouncyCastleProvider();
        X500Name issuer = new X500Name("CN=BC selection test root");
        Date from = new Date(System.currentTimeMillis() - 60000);
        Date until = new Date(System.currentTimeMillis() + 86400000);
        for (int serial = 1; serial <= 2; serial++) {
            JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(issuer,
                    BigInteger.valueOf(serial), from, until,
                    serial == 1 ? issuer : new X500Name("CN=BC selection test leaf"),
                    fixture.getCertificate(alias).getPublicKey());
            builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(serial == 1));
            X509Certificate certificate = new JcaX509CertificateConverter().setProvider(bc).getCertificate(
                    builder.build(new JcaContentSignerBuilder("SHA256withRSA").setProvider(bc).build(privateKey)));
            if (serial == 1) {
                rootCertificate = certificate;
            } else {
                leafCertificate = certificate;
            }
        }
    }

    /** Installs BC eighth for this test and enables explicit selection in its Spring context. */
    @BeforeEach
    public void bcAtEight() {
        originalProviders = Security.getProviders();
        Security.removeProvider("BC");
        assertEquals(8, Security.insertProviderAt(new BouncyCastleProvider(), 8));
        providersAtEight = Security.getProviders();
        configureOption("true");
    }

    /** Rebuilds the test context with the supplied force option, or its default when null. */
    private void configureOption(String value) {
        if (context != null) {
            context.close();
        }
        context = new AnnotationConfigApplicationContext();
        context.setEnvironment(new MockEnvironment());
        GlobalPropertyMetadataManager metadata = mock(GlobalPropertyMetadataManager.class);
        when(metadata.getPropertyMetadata(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE))
                .thenReturn(new CorePropertyMetadataManagerImpl().getKnownProperties().get(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE));
        PropertyProviderDispatcher dispatcher = mock(PropertyProviderDispatcher.class);
        PropertyProviderHelper propertyProviderHelper = mock(PropertyProviderHelper.class);
        when(dispatcher.getInternalOrExternalProperty(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE, null)).thenReturn(value);
        // Supply the flag through Domibus resolution, leaving Spring's property sources empty.
        // Create the property bean first to exercise its dependency cycle through decryption and EncryptionUtil.
        // Unused property administration and encrypted-value collaborators are omitted in this focused context.
        context.registerBean(DomibusPropertyProviderImpl.class, () -> new DomibusPropertyProviderImpl(
                metadata, dispatcher, new PrimitivePropertyTypesManager(defaultProperties), null,
                context.getEnvironment(), propertyProviderHelper, context.getBean(PasswordDecryptionService.class)));
        context.registerBean(PasswordDecryptionService.class, () -> new PasswordDecryptionServiceImpl(
                null, context.getBean(EncryptionUtil.class), null, null));
        context.register(SecurityProviderServiceImpl.class);
        context.register(EncryptionUtilImpl.class, DomibusSmpExtensions.class);
        context.refresh();
        securityProviderService = context.getBean(SecurityProviderService.class);
        certificates = new CertificateOperations(securityProviderService);
        assertSame(securityProviderService, context.getBean("securityProviderService"));
    }

    /** Closes the context and restores the saved provider instances and order even if closing fails. */
    @AfterEach
    public void restoreProviders() {
        try {
            if (context != null) {
                context.close();
            }
        } finally {
            for (Provider provider : Security.getProviders()) {
                Security.removeProvider(provider.getName());
            }
            for (Provider provider : originalProviders) {
                Security.addProvider(provider);
            }
        }
    }

    /** Verifies BC GCM encryption remains compatible with previously encrypted properties and payloads. */
    @Test
    public void storedEncryptionUsesBcAndReadsPreviousCiphertext() throws Exception {
        EncryptionUtilImpl encryption = context.getBean(EncryptionUtilImpl.class);
        SecretKey key = encryption.generateSecretKey();
        assertEquals(32, key.getEncoded().length);
        GCMParameterSpec iv = encryption.getSecretKeySpec(encryption.generateIV());
        byte[] plain = "Domibus encrypted property".getBytes(StandardCharsets.UTF_8);
        Cipher previous = Cipher.getInstance("AES/GCM/NoPadding", "BC");
        previous.init(Cipher.ENCRYPT_MODE, key, iv);
        assertEquals(new String(plain, StandardCharsets.UTF_8), encryption.decrypt(previous.doFinal(plain), key, iv));
        Cipher encrypt = encryption.getEncryptCipher(key, encryption.getSecretKeySpec(encryption.generateIV()));
        Cipher decrypt = encryption.getDecryptCipher(key, new GCMParameterSpec(128, encrypt.getIV()));
        assertEquals("BC", encrypt.getProvider().getName());
        assertEquals("BC", decrypt.getProvider().getName());
        byte[] payload = new byte[32768];
        Arrays.fill(payload, (byte) 42);
        assertArrayEquals(payload, decrypt.doFinal(encrypt.doFinal(payload)));
    }

    /** Checks application crypto does not reorder providers or redirect unrelated JCA selection. */
    @Test
    public void movingBcFromThreeToEightPreservesOtherSelections() throws Exception {
        Provider bc = Security.getProvider("BC");
        Security.removeProvider("BC");
        assertEquals(3, Security.insertProviderAt(bc, 3));
        List<String> previous = otherProviders();
        Security.removeProvider("BC");
        assertEquals(8, Security.insertProviderAt(bc, 8));
        assertEquals(previous, otherProviders());
        // Explicit BC selection in Domibus does not affect unrelated JCA calls.
        context.getBean(EncryptionUtilImpl.class).generateSecretKey();
        certificates.getNewKeystore("PKCS12");
        assertEquals(previous, otherProviders());
        assertNotEquals("BC", Cipher.getInstance("AES/GCM/NoPadding").getProvider().getName());
        assertArrayEquals(providersAtEight, Security.getProviders());
    }

    /** Captures unrelated default JCA selections to detect changes outside application operations. */
    private static List<String> otherProviders() throws Exception {
        return Arrays.asList(MessageDigest.getInstance("SHA-256").getProvider().getName(),
                new SecureRandom().getProvider().getName(),
                CertificateFactory.getInstance("X.509").getProvider().getName(),
                CertPathValidator.getInstance("PKIX").getProvider().getName());
    }

    /** Exercises PKCS12/JKS import, certificate add/update, reload and wrong-password rejection. */
    @Test
    public void storeImportAddUpdateAndReloadRetainKeysAndCertificates() throws Exception {
        for (String type : new String[]{"PKCS12", "JKS"}) {
            // This is the implementation selected when BC was first: BC for PKCS12,
            // the JDK for JKS. Exercise the same loadStore entry point as uploads.
            KeyStore previous = "PKCS12".equals(type) ? KeyStore.getInstance(type, "BC") : KeyStore.getInstance(type);
            previous.load(null, null);
            previous.setKeyEntry("private-key", privateKey, PASSWORD.toCharArray(), new Certificate[]{rootCertificate});
            KeyStore imported = certificates.loadStore(content(previous));
            assertEquals("PKCS12".equals(type) ? "BC" : previous.getProvider().getName(), imported.getProvider().getName());
            assertTrue(certificates.add(imported, rootCertificate, false));
            assertFalse(certificates.add(imported, leafCertificate, false));
            assertTrue(certificates.add(imported, leafCertificate, true));
            KeyStore reloaded = certificates.loadStore(content(imported));
            assertEquals(leafCertificate, reloaded.getCertificate("certificate"));
            assertArrayEquals(privateKey.getEncoded(), reloaded.getKey("private-key", PASSWORD.toCharArray()).getEncoded());
            assertEquals(rootCertificate, reloaded.getCertificate("private-key"));
            KeyStoreContentInfo badPassword = content(imported);
            badPassword.setPassword("wrong-password");
            assertThrows(CryptoException.class, () -> certificates.loadStore(badPassword));
        }
    }

    /** Preserves BC-first digest and randomness selection locally while unrelated callers retain normal JCA selection. */
    @Test
    public void bcFirstDigestsAndRandomStayBcAtEightWithoutAffectingOtherCallers() throws Exception {
        Provider bc = Security.getProvider("BC");
        Security.removeProvider("BC");
        assertEquals(1, Security.insertProviderAt(bc, 1));
        assertEquals("BC", MessageDigest.getInstance("SHA-256").getProvider().getName());
        SecureRandom baseline = new SecureRandom();
        assertEquals("BC", baseline.getProvider().getName());
        byte[] input = "BC-first baseline".getBytes(StandardCharsets.UTF_8);
        byte[] expected = MessageDigest.getInstance("SHA-256").digest(input);
        Security.removeProvider("BC");
        assertEquals(8, Security.insertProviderAt(bc, 8));

        assertEquals("BC", securityProviderService.sha256().getProvider().getName());
        assertArrayEquals(expected, securityProviderService.sha256().digest(input));
        assertEquals("BC", securityProviderService.newSecureRandom().getProvider().getName());
        assertEquals(baseline.getAlgorithm(), securityProviderService.newSecureRandom().getAlgorithm());
        assertNotEquals("BC", new SecureRandom().getProvider().getName());
        assertNotEquals("BC", MessageDigest.getInstance("SHA-256").getProvider().getName());
        assertArrayEquals(providersAtEight, Security.getProviders());
    }

    /** Checks upload and PEM chain parsing retain explicit-parameter EC support and caller-selected providers. */
    @Test
    public void certificateUploadAndChainParsingRetainBcExplicitEcSupport() throws Exception {
        byte[] encoded;
        try (InputStream input = getClass().getResourceAsStream("/eu/domibus/core/certificate/bc-first/explicit-cert.der")) {
            assertNotNull(input);
            encoded = org.apache.commons.io.IOUtils.toByteArray(input);
        }
        X509Certificate parsed = certificates.loadCertificate(encoded);
        assertTrue(parsed.getClass().getName().startsWith("org.bouncycastle."));
        parsed.verify(parsed.getPublicKey(), "BC");
        String pem = certificates.serializeCertificateChainIntoPemFormat(Collections.singletonList(parsed));
        assertEquals(parsed, certificates.deserializeCertificateChainFromPemFormat(pem, null).get(0));
        // A caller selecting a provider is still authoritative (normal RSA certificate).
        String rsaPem = certificates.serializeCertificateChainIntoPemFormat(Collections.singletonList(rootCertificate));
        String normalProvider = CertificateFactory.getInstance("X.509").getProvider().getName();
        X509Certificate explicit = certificates.deserializeCertificateChainFromPemFormat(rsaPem, normalProvider).get(0);
        assertFalse(explicit.getClass().getName().startsWith("org.bouncycastle."));
        assertArrayEquals(providersAtEight, Security.getProviders());
    }

    /** Verifies BC supplies salts without changing BCrypt cost, encoding or password verification. */
    @Test
    public void bcryptKeepsPasswordFormatAndUsesBcForSalt() {
        BCryptPasswordEncoder encoder = new SecurityBaseConfiguration().bcryptEncoder(securityProviderService);
        assertEquals("BC", ((SecureRandom) ReflectionTestUtils.getField(encoder, "random")).getProvider().getName());
        String hash = encoder.encode("existing-user-password");
        assertTrue(new BCryptPasswordEncoder().matches("existing-user-password", hash));
        assertFalse(encoder.matches("wrong-password", hash));
        assertTrue(hash.startsWith("$2a$10$"));
        assertArrayEquals(providersAtEight, Security.getProviders());
    }

    /** Verifies SMP trust validation uses BC and still rejects an untrusted chain. */
    @Test
    public void smpPkixUsesBcAndStillRejectsUntrustedChains() throws Exception {
        KeyStore trust = certificates.getNewKeystore("JKS");
        trust.setCertificateEntry("root", rootCertificate);
        DomibusCertificateValidator validator = new DomibusCertificateValidator(null, trust, null, Collections.emptyList());
        context.getAutowireCapableBeanFactory().autowireBean(validator);
        context.getAutowireCapableBeanFactory().initializeBean(validator, "testSmpValidator");
        assertSame(securityProviderService, ReflectionTestUtils.getField(validator, "securityProviderService"));
        assertEquals("BC", validator.getCryptoProvider());
        assertEquals("BC", validator.getCertificateFactory().getProvider().getName());
        validator.verifyTrust(new X509Certificate[]{leafCertificate}, false, Collections.emptyList(), Collections.emptyList());
        validator.setTrustStore(certificates.getNewKeystore("JKS"));
        assertThrows(WSSecurityException.class,
                () -> validator.verifyTrust(new X509Certificate[]{leafCertificate}, false, Collections.emptyList(), Collections.emptyList()));
        assertArrayEquals(providersAtEight, Security.getProviders());
    }

    /** Verifies all SMP protocol readers retain BC certificate support with BC eighth. */
    @Test
    public void allThreeSmpReadersParseBcCertificatesAtPositionEight() throws Exception {
        verifySmpReaders(true, "explicit-cert.der");
    }

    /** Verifies disabling the option preserves the discovery client's parsing and invalid-input behavior. */
    @Test
    public void disabledSmpReadersRetainOriginalCertificateParsing() throws Exception {
        configureOption("false");
        verifySmpReaders(false, "named-cert.pem");
    }

    /** Exercises the configured Peppol, OASIS1 and OASIS2 readers without changing the provider list. */
    private void verifySmpReaders(boolean enabled, String fixture) throws Exception {
        DomibusSmpExtensions factory = context.getBean(DomibusSmpExtensions.class);
        List<IExtension> configuredExtensions = List.of(
                new PeppolSMPExtension(), new OasisSMP10Extension(), new OasisSMP20Extension());
        QName[] names = {
                new QName("http://busdox.org/serviceMetadata/publishing/1.0/", "SignedServiceMetadata"),
                new QName("http://docs.oasis-open.org/bdxr/ns/SMP/2016/05", "SignedServiceMetadata"),
                new QName("http://docs.oasis-open.org/bdxr/ns/SMP/2/ServiceMetadata", "ServiceMetadata")
        };
        byte[] content;
        try (InputStream input = getClass().getResourceAsStream("/eu/domibus/core/certificate/bc-first/" + fixture)) {
            assertNotNull(input);
            content = org.apache.commons.io.IOUtils.toByteArray(input);
        }
        Method parse = AbstractServiceMetadataReader.class.getDeclaredMethod("getX509CertificateFromByteArray", byte[].class, String.class);
        parse.setAccessible(true);
        assertEquals(names.length, configuredExtensions.size());
        for (int i = 0; i < configuredExtensions.size(); i++) {
            IExtension original = configuredExtensions.get(i);
            IExtension extension = ReflectionTestUtils.invokeMethod(factory, "withSecurityProvider", original);
            assertNotNull(extension);
            assertTrue(extension.handles(names[i], SMPServiceMetadata.class));
            Object reader = extension.getParser(names[i], SMPServiceMetadata.class);
            X509Certificate certificate = (X509Certificate) parse.invoke(reader, content, "https://example.invalid/as4");
            assertNotNull(certificate);
            if (enabled) {
                assertTrue(certificate.getClass().getName().startsWith("org.bouncycastle."));
            } else {
                assertEquals(CertificateFactory.getInstance("X.509").generateCertificate(
                        new ByteArrayInputStream(content)).getClass(), certificate.getClass());
            }
            certificate.verify(certificate.getPublicKey(), "BC");
            assertNull(parse.invoke(reader, null, "https://example.invalid/as4"));
            assertNull(parse.invoke(reader, new byte[]{1, 2, 3}, "https://example.invalid/as4"));
        }
        assertArrayEquals(providersAtEight, Security.getProviders());
    }

    /** Checks the unchanged CSRF configuration retains its cookie semantics and UUID token format. */
    @Test
    public void csrfCookieBehaviorAndTokenFormatStayCompatible() {
        CsrfTokenRepository repository = new SecurityBaseConfiguration().tokenRepository();
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        CsrfToken token = repository.generateToken(request);
        assertEquals("X-XSRF-TOKEN", token.getHeaderName());
        assertEquals("_csrf", token.getParameterName());
        assertEquals(4, UUID.fromString(token.getToken()).version());
        repository.saveToken(token, request, response);
        assertFalse(response.getCookie("XSRF-TOKEN").isHttpOnly());
        request.setCookies(response.getCookie("XSRF-TOKEN"));
        assertEquals(token.getToken(), repository.loadToken(request).getToken());
        repository.saveToken(null, request, new MockHttpServletResponse());
        assertNull(repository.loadToken(request));
    }

    /** Preserves UTF-8 encoding and lowercase hex for all input types with either provider selection. */
    @Test
    public void sha256HexPreservesContentAcrossInputTypes() throws Exception {
        String text = "Domibus AS4 café";
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        String expected = "57ad65565378460224e6d226a2553320c915cc8067c3c64dda51bfe5b7df8155";
        for (String option : new String[]{"false", "true"}) {
            configureOption(option);
            assertEquals(expected, securityProviderService.sha256Hex(text));
            assertEquals(expected, securityProviderService.sha256Hex(bytes));
            try (InputStream inputStream = new ByteArrayInputStream(bytes)) {
                assertEquals(expected, securityProviderService.sha256Hex(inputStream));
            }
            assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", securityProviderService.sha256Hex(""));
            assertArrayEquals(providersAtEight, Security.getProviders());
        }
    }

    /** Leaves stream ownership with the caller on success and propagates the original read failure. */
    @Test
    public void sha256HexPreservesStreamOwnershipAndReadErrors() throws Exception {
        byte[] content = "abc".getBytes(StandardCharsets.UTF_8);
        for (String option : new String[]{"false", "true"}) {
            configureOption(option);
            ByteArrayInputStream inputStream = spy(new ByteArrayInputStream(content));
            try (inputStream) {
                assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                        securityProviderService.sha256Hex(inputStream));
                verify(inputStream, never()).close();
            }
            verify(inputStream).close();

            IOException failure = new IOException("test read failure");
            AtomicBoolean closed = new AtomicBoolean();
            try (InputStream failingStream = new InputStream() {
                /** Simulates an input failure without involving provider selection. */
                @Override
                public int read() throws IOException {
                    throw failure;
                }

                /** Records whether the digest operation takes ownership of the stream. */
                @Override
                public void close() {
                    closed.set(true);
                }
            }) {
                assertSame(failure, assertThrows(IOException.class,
                        () -> securityProviderService.sha256Hex(failingStream)));
                assertFalse(closed.get());
            }
            assertTrue(closed.get());
        }
    }

    /** Verifies enabled forcing reports a missing BC provider through Domibus exceptions. */
    @Test
    public void missingProviderUsesDomibusExceptions() throws Exception {
        Provider bc = Security.getProvider("BC");
        Security.removeProvider("BC");
        try {
            CryptoException exception = assertThrows(CryptoException.class, securityProviderService::getProvider);
            assertTrue(exception.getMessage().contains("BC is not registered"));
            assertThrows(CryptoException.class, securityProviderService::sha256);
            assertThrows(CryptoException.class, () -> securityProviderService.sha256Hex("test"));
            assertThrows(CryptoException.class, () -> securityProviderService.sha256Hex(new byte[0]));
            try (InputStream inputStream = new ByteArrayInputStream(new byte[0])) {
                assertThrows(CryptoException.class, () -> securityProviderService.sha256Hex(inputStream));
            }
            assertThrows(CryptoException.class, securityProviderService::newSecureRandom);
            assertThrows(CryptoException.class, () -> certificates.getNewKeystore("PKCS12"));
        } finally {
            Security.insertProviderAt(bc, 8);
        }
    }

    /** Checks both cipher directions retain their domain error messages with either provider selection. */
    @Test
    public void cipherInitializationFailuresRetainOperationContext() {
        for (String value : new String[]{"false", "true"}) {
            configureOption(value);
            EncryptionUtilImpl encryption = context.getBean(EncryptionUtilImpl.class);
            SecretKey invalidKey = new SecretKeySpec(new byte[1], "AES");
            GCMParameterSpec iv = new GCMParameterSpec(128, new byte[12]);
            DomibusEncryptionException encryptFailure = assertThrows(DomibusEncryptionException.class,
                    () -> encryption.getEncryptCipher(invalidKey, iv));
            DomibusEncryptionException decryptFailure = assertThrows(DomibusEncryptionException.class,
                    () -> encryption.getDecryptCipher(invalidKey, iv));
            assertTrue(encryptFailure.getMessage().contains("Error initializing cipher for encrypt mode"));
            assertTrue(decryptFailure.getMessage().contains("Error initializing cipher for decrypt mode"));
            assertNotNull(encryptFailure.getCause());
            assertNotNull(decryptFailure.getCause());
        }
    }

    /** Checks unavailable algorithms retain the crypto, certificate and archive failure contracts. */
    @Test
    public void unavailableAlgorithmsRetainTheCauseInDomibusExceptions() {
        Provider bc = Security.getProvider("BC");
        Security.removeProvider("BC");
        Security.insertProviderAt(new Provider("BC", "1.0", "Test provider without services") {
        }, 8);
        try {
            assertThrows(NoSuchAlgorithmException.class, () -> securityProviderService.messageDigest("SHA-256"));
            DomibusCertificateException certificateFailure = assertThrows(DomibusCertificateException.class,
                    () -> certificates.extractFingerprints(rootCertificate));
            assertTrue(certificateFailure.getCause() instanceof NoSuchAlgorithmException);
            FileSystemEArchivePersistence archive = new FileSystemEArchivePersistence(
                    null, null, null, null, null, null, securityProviderService);
            DomibusEArchiveException archiveFailure = assertThrows(DomibusEArchiveException.class,
                    () -> ReflectionTestUtils.invokeMethod(archive, "getMessageDigest"));
            assertTrue(archiveFailure.getMessage().contains("SHA-256 should be supported"));
            CryptoException digest = assertThrows(CryptoException.class, securityProviderService::sha256);
            assertTrue(digest.getCause() instanceof NoSuchAlgorithmException);
            CryptoException random = assertThrows(CryptoException.class, securityProviderService::newSecureRandom);
            assertTrue(random.getCause() instanceof NoSuchAlgorithmException);
        } finally {
            Security.removeProvider("BC");
            Security.insertProviderAt(bc, 8);
        }
    }

    /** Exercises real Domibus defaults and explicit false across certificates, stores, encryption and hashes. */
    @Test
    public void missingAndFalseOptionsUseTheOriginalProviders() throws Exception {
        for (String value : new String[]{null, "false"}) {
            configureOption(value);
            assertFalse(securityProviderService.isBouncyCastleSelectionForced());
            assertEquals(MessageDigest.getInstance("SHA-256").getProvider(), securityProviderService.sha256().getProvider());
            assertEquals(new SecureRandom().getProvider(), securityProviderService.newSecureRandom().getProvider());
            assertEquals(CertificateFactory.getInstance("X.509").getProvider(), securityProviderService.certificateFactory("X.509").getProvider());
            for (String type : new String[]{"PKCS12", "JKS"}) {
                assertEquals(KeyStore.getInstance(type).getProvider(), certificates.getNewKeystore(type).getProvider());
            }
            assertEquals(CertificateFactory.getInstance("X.509").generateCertificate(
                    new ByteArrayInputStream(rootCertificate.getEncoded())).getClass(),
                    certificates.loadCertificate(rootCertificate.getEncoded()).getClass());
            String pem = certificates.serializeCertificateChainIntoPemFormat(Collections.singletonList(rootCertificate));
            assertEquals(rootCertificate, certificates.deserializeCertificateChainFromPemFormat(pem, null).get(0));
            assertEquals(org.apache.commons.codec.binary.Hex.encodeHexString(
                    MessageDigest.getInstance("SHA-256").digest(rootCertificate.getEncoded())), certificates.extractFingerprints(rootCertificate));
            FileSystemEArchivePersistence archive = new FileSystemEArchivePersistence(
                    null, null, null, null, null, null, securityProviderService);
            MessageDigest archiveDigest = ReflectionTestUtils.invokeMethod(archive, "getMessageDigest");
            assertEquals(MessageDigest.getInstance("SHA-256").getProvider(), archiveDigest.getProvider());
            EncryptionUtilImpl encryption = context.getBean(EncryptionUtilImpl.class);
            SecretKey key = encryption.generateSecretKey();
            GCMParameterSpec iv = encryption.getSecretKeySpec(encryption.generateIV());
            Cipher encrypt = encryption.getEncryptCipher(key, iv);
            assertEquals(Cipher.getInstance("AES/GCM/NoPadding").getProvider(), encrypt.getProvider());
            assertArrayEquals(new byte[]{1, 2, 3}, encryption.getDecryptCipher(key, iv).doFinal(encrypt.doFinal(new byte[]{1, 2, 3})));
            assertNull(ReflectionTestUtils.getField(new SecurityBaseConfiguration().bcryptEncoder(securityProviderService), "random"));
            assertArrayEquals(providersAtEight, Security.getProviders());
        }
    }

    /** Verifies disabled operations remain usable when BC is absent. */
    @Test
    public void disabledOptionDoesNotRequireBcForPreviouslyUnqualifiedOperations() throws Exception {
        configureOption("false");
        Provider bc = Security.getProvider("BC");
        Security.removeProvider("BC");
        try {
            assertNotNull(securityProviderService.sha256());
            assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", securityProviderService.sha256Hex(""));
            assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", securityProviderService.sha256Hex(new byte[0]));
            try (InputStream inputStream = new ByteArrayInputStream(new byte[0])) {
                assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", securityProviderService.sha256Hex(inputStream));
            }
            assertNotNull(securityProviderService.newSecureRandom());
            assertNotNull(certificates.getNewKeystore("PKCS12"));
            assertNotNull(certificates.loadCertificate(rootCertificate.getEncoded()));
            assertNotNull(context.getBean(EncryptionUtilImpl.class).generateSecretKey());
            assertNotNull(new SecurityBaseConfiguration().bcryptEncoder(securityProviderService));
            assertNull(Security.getProvider("BC"));
        } finally {
            Security.insertProviderAt(bc, 8);
        }
    }

    /** Checks disabled SMP validation retains normal certificate-factory and PKIX selection. */
    @Test
    public void disabledOptionRestoresDefaultSmpValidation() throws Exception {
        configureOption("false");
        KeyStore trust = certificates.getNewKeystore("JKS");
        trust.setCertificateEntry("root", rootCertificate);
        DomibusCertificateValidator validator = new DomibusCertificateValidator(null, trust, null, Collections.emptyList());
        context.getAutowireCapableBeanFactory().autowireBean(validator);
        context.getAutowireCapableBeanFactory().initializeBean(validator, "disabledSmpValidator");
        assertNull(validator.getCryptoProvider());
        assertEquals(CertificateFactory.getInstance("X.509").getProvider(), validator.getCertificateFactory().getProvider());
        validator.verifyTrust(new X509Certificate[]{leafCertificate}, false, Collections.emptyList(), Collections.emptyList());
        assertArrayEquals(providersAtEight, Security.getProviders());
    }

    /** Verifies false does not exclude BC when ordinary JCA selection chooses it. */
    @Test
    public void disabledOptionStillAllowsBcThroughNormalProviderOrder() {
        configureOption("false");
        Provider bc = Security.getProvider("BC");
        Security.removeProvider("BC");
        Security.insertProviderAt(bc, 1);
        try {
            assertEquals("BC", securityProviderService.sha256().getProvider().getName());
            assertEquals("BC", securityProviderService.newSecureRandom().getProvider().getName());
        } finally {
            Security.removeProvider("BC");
            Security.insertProviderAt(bc, 8);
        }
    }

    /** Serializes a real store into the upload DTO without writing private-key material to disk. */
    private static KeyStoreContentInfo content(KeyStore store) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        store.store(output, PASSWORD.toCharArray());
        KeyStoreContentInfo info = new KeyStoreContentInfo();
        info.setName("test-store");
        info.setType(store.getType());
        info.setPassword(PASSWORD);
        info.setContent(output.toByteArray());
        return info;
    }

    /**
     * Exposes certificate mutation and empty-store fixtures while retaining production upload/loading paths.
     *
     * @author Cosmin Baciu
     * @since 5.2.3
     */
    private static class CertificateOperations extends CertificateServiceImpl {

        private final SecurityProviderService securityProviderService;

        private final CertificateHelper certificateHelper;

        /** Creates the certificate service after its provider-policy Spring bean is initialized. */
        CertificateOperations(SecurityProviderService securityProviderService) {
            this(securityProviderService, new CertificateHelper());
        }

        /** Shares the real store helper; unused persistence and REST collaborators are omitted. */
        private CertificateOperations(SecurityProviderService securityProviderService, CertificateHelper certificateHelper) {
            super(null, null, null, null, certificateHelper, null, null, null,
                    new SecurityUtilImpl(), null, null, mock(FieldBlacklistValidator.class), null, securityProviderService);
            this.securityProviderService = securityProviderService;
            this.certificateHelper = certificateHelper;
        }

        /** Creates an empty fixture with the same explicit-provider policy as certificate administration. */
        KeyStore getNewKeystore(String type) throws Exception {
            if (securityProviderService.isBouncyCastleSelectionForced()) {
                return certificateHelper.getNewKeystore(type, securityProviderService.getProvider());
            }
            return certificateHelper.getNewKeystore(type);
        }

        /** Exercises real add/update behavior without the persistence boundary. */
        boolean add(KeyStore store, X509Certificate certificate, boolean overwrite) {
            return doAddCertificate(store, certificate, "certificate", overwrite);
        }
    }

}
