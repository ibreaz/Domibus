package eu.domibus.core.crypto;

import eu.domibus.common.DomibusCacheConstants;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

import static eu.domibus.core.cache.DomibusCacheKeyGeneratorConfiguration.CURRENT_DOMAIN_CACHE_KEY_GENERATOR;
import static eu.domibus.core.crypto.TLSGenericCertificateManagerImpl.TLS_GENERIC_CACHE;

/**
 * @author Ionut Breaz
 * @since 5.2
 */

@Service
public class TLSGenericCertificateManagerHelper {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TLSGenericCertificateManagerHelper.class);

    // This method need to be in a different class than the caller to work
    @CacheEvict(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = TLS_GENERIC_CACHE, keyGenerator = CURRENT_DOMAIN_CACHE_KEY_GENERATOR)
    public void resetCache() {
        LOG.trace("Evicting the TLS Generic cache.");
    }
}
