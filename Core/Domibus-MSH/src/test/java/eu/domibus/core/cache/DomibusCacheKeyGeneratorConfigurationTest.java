package eu.domibus.core.cache;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.encryption.EncryptionUsage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.interceptor.KeyGenerator;

import java.lang.reflect.Method;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DomibusCacheKeyGeneratorConfigurationTest {

    @Mock
    private DomainContextProvider domainContextProvider;

    private DomibusCacheKeyGeneratorConfiguration configuration;

    @BeforeEach
    void setUp() {
        configuration = new DomibusCacheKeyGeneratorConfiguration(domainContextProvider);
    }

    @Test
    void currentDomainCacheKeyGeneratorReturnsCurrentDomainCode() throws Exception {
        when(domainContextProvider.getCurrentDomain()).thenReturn(new Domain("domain1", "Domain 1"));

        Object key = configuration.currentDomainCacheKeyGenerator().generate(this, cacheMethod("noArguments"));

        assertEquals("domain1", key);
    }

    @Test
    void currentDomainCacheKeyGeneratorReturnsEmptyKeyWithoutCurrentDomain() throws Exception {
        Object key = configuration.currentDomainCacheKeyGenerator().generate(this, cacheMethod("noArguments"));

        assertEquals("", key);
    }

    @Test
    void explicitCacheKeyGeneratorUsesLegacyKeyValue() throws Exception {
        DomibusCacheKey cacheKey = new DomibusCacheKey.CertificateValidation("domain1", "certificateAlias", "fingerprint");

        Object key = configuration.explicitCacheKeyGenerator().generate(
                this, cacheMethod("multipleArguments", Object.class, Object.class), cacheKey, "ignored");

        assertEquals("domain1certificateAliasfingerprint", key);
    }

    /**
     * The validation result of a certificate must not be reused after the certificate is replaced under the same
     * alias, so the key differs when the fingerprint differs, and when the alias holds no certificate.
     */
    @Test
    void certificateValidationKeyIdentifiesTheCertificateOfTheAlias() {
        final String keyOfPreviousCertificate = new DomibusCacheKey.CertificateValidation("domain1", "certificateAlias", "previousFingerprint").getValue();
        final String keyOfRenewedCertificate = new DomibusCacheKey.CertificateValidation("domain1", "certificateAlias", "renewedFingerprint").getValue();
        final String keyWithoutCertificate = new DomibusCacheKey.CertificateValidation("domain1", "certificateAlias", null).getValue();

        assertEquals("domain1certificateAliaspreviousFingerprint", keyOfPreviousCertificate);
        assertNotEquals(keyOfPreviousCertificate, keyOfRenewedCertificate);
        assertNotEquals(keyOfPreviousCertificate, keyWithoutCertificate);
    }

    @Test
    void explicitCacheKeyGeneratorRejectsARefactoredParameterOrder() throws Exception {
        KeyGenerator keyGenerator = configuration.explicitCacheKeyGenerator();
        Method method = cacheMethod("multipleArguments", Object.class, Object.class);

        assertThrows(DomibusCoreException.class,
                () -> keyGenerator.generate(this, method, "not-a-cache-key", new DomibusCacheKey.Property("key")));
    }

    @Test
    void explicitCacheKeysPreserveLegacyKeyFormats() {
        assertEquals("123https://ocsp.exampleCN=issuer",
                new DomibusCacheKey.Ocsp(BigInteger.valueOf(123), "https://ocsp.example", "CN=issuer").getValue());
        assertEquals("domain1PAYLOAD",
                new DomibusCacheKey.EncryptionKey("domain1", EncryptionUsage.PAYLOAD).getValue());
        assertEquals("domain1https://endpoint.exampletruepModeKeyrsa",
                new DomibusCacheKey.DispatchClient(
                        "domain1", "https://endpoint.example", true, "pModeKey", "rsa").getValue());
        assertEquals("domain1:propertyName",
                new DomibusCacheKey.Property("domain1:propertyName").getValue());
        assertEquals("lookup-key",
                new DomibusCacheKey.DynamicDiscovery("lookup-key").getValue());
        assertEquals("domain1:propertyName",
                new DomibusCacheKey.VaultProperty("domain1:propertyName").getValue());
    }

    private Method cacheMethod(String methodName, Class<?>... parameterTypes) throws NoSuchMethodException {
        return CacheMethods.class.getDeclaredMethod(methodName, parameterTypes);
    }

    private static class CacheMethods {
        void noArguments() {
        }

        void multipleArguments(Object first, Object second) {
        }
    }
}
