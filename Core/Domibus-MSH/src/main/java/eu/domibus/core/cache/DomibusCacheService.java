package eu.domibus.core.cache;

import eu.domibus.common.DomibusCacheConstants;
import org.bouncycastle.cert.ocsp.OCSPException;
import org.bouncycastle.operator.OperatorCreationException;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.util.function.Supplier;

import static eu.domibus.api.cache.DomibusLocalCacheService.*;
import static eu.domibus.core.cache.DomibusCacheKeyGeneratorConfiguration.EXPLICIT_CACHE_KEY_GENERATOR;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.CERT_VALIDATION_BY_ALIAS;

/**
 * Cache proxy for values whose key is explicitly created from several business parameters.
 *
 * @since 5.2.2
 * @author Cosmin Baciu
 */
@Service
public class DomibusCacheService {

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = OCSP_BY_CERT, keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR)
    public boolean getOcspResult(DomibusCacheKey.Ocsp cacheKey, OcspResultLoader valueLoader)
            throws OCSPException, CertificateEncodingException, IOException, OperatorCreationException,
            NoSuchAlgorithmException, KeyManagementException {
        return valueLoader.get();
    }

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = CERT_VALIDATION_BY_ALIAS, keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR)
    public <T> T getCertificateValidationResult(DomibusCacheKey.CertificateValidation cacheKey, Supplier<T> valueLoader) {
        return valueLoader.get();
    }

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = "encryptionKey", keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR)
    public <T> T getEncryptionKey(DomibusCacheKey.EncryptionKey cacheKey, Supplier<T> valueLoader) {
        return valueLoader.get();
    }

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DISPATCH_CLIENT, keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR)
    public <T> T getDispatchClient(DomibusCacheKey.DispatchClient cacheKey, Supplier<T> valueLoader) {
        return valueLoader.get();
    }

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DOMIBUS_PROPERTY_CACHE, keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR)
    public String getProperty(DomibusCacheKey.Property cacheKey, Supplier<String> valueLoader) {
        return valueLoader.get();
    }

    @CacheEvict(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DOMIBUS_PROPERTY_CACHE,
            keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR, beforeInvocation = true)
    public void evictProperty(DomibusCacheKey.Property cacheKey) {
        // The cache is evicted by the annotation before this method is invoked.
    }

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DYNAMIC_DISCOVERY_ENDPOINT, keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR)
    public <T> T getDynamicDiscoveryEndpoint(DomibusCacheKey.DynamicDiscovery cacheKey, Supplier<T> valueLoader) {
        return valueLoader.get();
    }

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = DOMIBUS_VAULT_MANAGED_PROPERTIES, keyGenerator = EXPLICIT_CACHE_KEY_GENERATOR)
    public boolean isPropertyManagedInVault(DomibusCacheKey.VaultProperty cacheKey, Supplier<Boolean> valueLoader) {
        return valueLoader.get();
    }

    @FunctionalInterface
    public interface OcspResultLoader {

        boolean get() throws OCSPException, CertificateEncodingException, IOException, OperatorCreationException,
                NoSuchAlgorithmException, KeyManagementException;
    }
}
