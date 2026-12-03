package eu.domibus.core.cache;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.crypto.TLSGenericCertificateManager;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.crypto.TLSGenericCertificateManagerHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.KeyGenerator;
import org.springframework.context.ApplicationContext;

import java.security.KeyStore;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static eu.domibus.core.cache.DomibusCacheKeyGeneratorConfiguration.*;
import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.CERT_VALIDATION_BY_ALIAS;
import static eu.domibus.core.crypto.TLSGenericCertificateManagerImpl.TLS_GENERIC_CACHE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @since 5.2.2
 * @author Cosmin Baciu
 */
class DomibusCacheKeyGeneratorIT extends AbstractTomcatTestIT {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private DomainContextProvider domainContextProvider;

    @Autowired
    private TLSGenericCertificateManager tlsGenericCertificateManager;

    @Autowired
    private TLSGenericCertificateManagerHelper tlsGenericCertificateManagerHelper;

    @Autowired
    private DomibusCacheService domibusCacheService;

    private Cache tlsGenericCache;
    private Cache certificateValidationCache;

    @BeforeEach
    void setUp() {
        tlsGenericCache = cacheManager.getCache(TLS_GENERIC_CACHE);
        assertNotNull(tlsGenericCache);
        tlsGenericCache.clear();

        certificateValidationCache = cacheManager.getCache(CERT_VALIDATION_BY_ALIAS);
        assertNotNull(certificateValidationCache);
        certificateValidationCache.clear();
    }

    @AfterEach
    void tearDown() {
        tlsGenericCache.clear();
        certificateValidationCache.clear();
    }

    @Test
    void allNamedKeyGeneratorsAreAvailable() {
        List.of(
                CURRENT_DOMAIN_CACHE_KEY_GENERATOR,
                EXPLICIT_CACHE_KEY_GENERATOR
        ).forEach(beanName -> assertNotNull(applicationContext.getBean(beanName, KeyGenerator.class)));
    }

    @Test
    void currentDomainKeyGeneratorUsesSameKeyForCacheableAndEvict() {
        KeyStore truststore = tlsGenericCertificateManager.getTLSGenericTruststore();
        assertNotNull(truststore);

        Domain currentDomain = domainContextProvider.getCurrentDomain();
        String cacheKey = currentDomain == null ? "" : currentDomain.getCode();
        assertNotNull(tlsGenericCache.get(cacheKey));

        tlsGenericCertificateManagerHelper.resetCache();

        assertNull(tlsGenericCache.get(cacheKey));
    }

    @Test
    void explicitCacheKeyCachesByLegacyStringValue() {
        DomibusCacheKey.CertificateValidation cacheKey =
                new DomibusCacheKey.CertificateValidation("domain1", "certificateAlias", "fingerprint");
        AtomicInteger loadCount = new AtomicInteger();

        boolean firstResult = domibusCacheService.getCertificateValidationResult(cacheKey, () -> {
            loadCount.incrementAndGet();
            return true;
        });
        boolean cachedResult = domibusCacheService.getCertificateValidationResult(cacheKey, () -> {
            loadCount.incrementAndGet();
            return false;
        });

        assertTrue(firstResult);
        assertTrue(cachedResult);
        assertEquals(1, loadCount.get());
        assertNotNull(certificateValidationCache.get("domain1certificateAliasfingerprint"));
    }
}
