package eu.domibus.core.cache.ehcache;

import eu.domibus.AbstractTomcatTestIT;
import org.ehcache.config.ResourceType;
import org.ehcache.config.units.EntryUnit;
import org.ehcache.config.units.MemoryUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.jcache.JCacheCacheManager;

import java.time.Duration;

/**
 * @author Stefan Lacatusu
 * @since 5.2.2
 */
public class DomibusCacheConfigurationIT extends AbstractTomcatTestIT {

    @Autowired
    org.springframework.cache.CacheManager cacheManagerBean;

    @Test
    public void testCacheJmsDestinationsOverwriteSetup() {

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) cacheManagerBean;

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> jmsDestinationsCache = nativeManager.getCache("jmsDestinations", Object.class, Object.class);

        Assertions.assertNotNull(jmsDestinationsCache);

        // Get expiry policy for jmsDestinations
        Assertions.assertEquals(Duration.ofMinutes(3),
                jmsDestinationsCache.getRuntimeConfiguration().getExpiryPolicy().getExpiryForCreation(null, null));

        // Get Resource pool size for  jmsDestinationsCache
        Assertions.assertEquals(1,
                jmsDestinationsCache.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size and unit for jmsDestinationsCache
        Assertions.assertEquals(2000,
                jmsDestinationsCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());
        Assertions.assertEquals(EntryUnit.ENTRIES,
                jmsDestinationsCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());

    }

    @Test
    public void testCacheLookupOverwriteSetup() {

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) cacheManagerBean;

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> lookupInfoCache = nativeManager.getCache("lookupInfo", Object.class, Object.class);

        Assertions.assertNotNull(lookupInfoCache);

        // Get expiry policy for lookupInfoCache
        org.ehcache.expiry.ExpiryPolicy<?, ?> policyCacheExternalExpiry =
                lookupInfoCache.getRuntimeConfiguration().getExpiryPolicy();

        Assertions.assertEquals(Duration.ofMinutes(60),
                policyCacheExternalExpiry.getExpiryForCreation(null, null));
        Assertions.assertNull(policyCacheExternalExpiry.getExpiryForUpdate(null, null, null));

        // Get Resource pool size for  lookupInfoCache
        Assertions.assertEquals(1,
                lookupInfoCache.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size and unit for lookupInfoCache
        Assertions.assertEquals(5000,
                lookupInfoCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());
        Assertions.assertEquals(EntryUnit.ENTRIES,
                lookupInfoCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());

    }


    @Test
    public void testCacheCrlByUrlOverwriteSetup() {

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) cacheManagerBean;

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> crlByUrlCache = nativeManager.getCache("crlByUrl", Object.class, Object.class);

        Assertions.assertNotNull(crlByUrlCache);

        // Get expiry policy for crlByUrlCache
        Assertions.assertEquals(Duration.ofMinutes(2),
                crlByUrlCache.getRuntimeConfiguration().getExpiryPolicy().getExpiryForCreation(null, null));

        // Get Resource pool size for  crlByUrlCache
        Assertions.assertEquals(2,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size for crlByUrlCache
        Assertions.assertEquals(10,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());
        Assertions.assertEquals(MemoryUnit.MB,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());

        // Get heap size for crlByUrlCache
        Assertions.assertEquals(15,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.OFFHEAP).getSize());
        Assertions.assertEquals(MemoryUnit.MB,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());

    }


    @Test
    public void testCachePolicyCacheExternalOverwriteSetup() {

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) cacheManagerBean;

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheExternal = nativeManager.getCache("policyCacheExternal", Object.class, Object.class);

        Assertions.assertNotNull(policyCacheExternal);

        // Get expiry policy for policyCacheExternal
        Assertions.assertEquals(Duration.ofMinutes(60),
                policyCacheExternal.getRuntimeConfiguration().getExpiryPolicy().getExpiryForCreation(null, null));

        // Get Resource pool size for  policyCacheExternal
        Assertions.assertEquals(1,
                policyCacheExternal.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size and unit for policyCacheExternal
        Assertions.assertEquals(5000,
                policyCacheExternal.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());

        Assertions.assertEquals(EntryUnit.ENTRIES,
                policyCacheExternal.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());

    }
}
