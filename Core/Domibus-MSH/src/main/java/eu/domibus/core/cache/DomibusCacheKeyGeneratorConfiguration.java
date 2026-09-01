package eu.domibus.core.cache;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import org.springframework.cache.interceptor.KeyGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cache key generators used when the cache key cannot be derived from all method arguments.
 *
 * @since 5.2.2
 * @author Cosmin Baciu
 */
@Configuration
public class DomibusCacheKeyGeneratorConfiguration {

    public static final String CURRENT_DOMAIN_CACHE_KEY_GENERATOR = "currentDomainCacheKeyGenerator";
    public static final String EXPLICIT_CACHE_KEY_GENERATOR = "explicitCacheKeyGenerator";

    private final DomainContextProvider domainContextProvider;

    public DomibusCacheKeyGeneratorConfiguration(DomainContextProvider domainContextProvider) {
        this.domainContextProvider = domainContextProvider;
    }

    @Bean(CURRENT_DOMAIN_CACHE_KEY_GENERATOR)
    public KeyGenerator currentDomainCacheKeyGenerator() {
        return (target, method, params) -> {
            Domain currentDomain = domainContextProvider.getCurrentDomain();
            return currentDomain == null ? "" : currentDomain.getCode();
        };
    }

    @Bean(EXPLICIT_CACHE_KEY_GENERATOR)
    public KeyGenerator explicitCacheKeyGenerator() {
        return (target, method, params) -> {
            if (params.length == 0 || !(params[0] instanceof DomibusCacheKey cacheKey)) {
                throw new DomibusCoreException("The first parameter of an explicitly cached method must be a DomibusCacheKey: " + method);
            }
            return cacheKey.getValue();
        };
    }
}
