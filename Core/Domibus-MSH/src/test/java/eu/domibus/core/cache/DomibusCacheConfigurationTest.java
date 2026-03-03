package eu.domibus.core.cache;

import mockit.*;
import mockit.integration.junit4.JMockit;
import org.ehcache.config.ResourceType;
import org.ehcache.config.units.EntryUnit;
import org.ehcache.config.units.MemoryUnit;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.cache.jcache.JCacheCacheManager;
import org.springframework.core.io.Resource;

import javax.cache.configuration.Configuration;
import javax.cache.spi.CachingProvider;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * @author Cosmin Baciu
 * @author Catalin Enache
 * @since 4.0
 */
@RunWith(JMockit.class)
public class DomibusCacheConfigurationTest {

    @Tested
    DomibusCacheConfiguration domibusCacheConfiguration;

    private void prepareTestEhCacheFiles() {
        Deencapsulation.setField(domibusCacheConfiguration, "defaultEhCacheFile", "config/ehcache/ehcache-default-test.xml");
        Deencapsulation.setField(domibusCacheConfiguration, "externalEhCacheFile", "target/test-classes/conf/domibus/internal/ehcache-test.xml");
    }

    @Test
    public void test_cacheManagerExternalFilePresent(@Mocked DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = true;

            domibusCacheDynamicExpiryPolicy.getExpiryForCreation(null, null);
            result = Duration.ofMinutes(10);

            domibusCacheDynamicExpiryPolicy.getExpiryForUpdate(null, null, null);
            result = Duration.ofMinutes(15);
        }};

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        org.ehcache.Cache<?, ?> policyCacheExternal = nativeManager.getCache("policyCacheExternal", Object.class, Object.class);

        Assert.assertNotNull(policyCacheDefault);
        Assert.assertNotNull(policyCacheExternal);

        // Get expiry policy for policyCacheExternal
        Assert.assertEquals(Duration.ofMinutes(60),
                policyCacheExternal.getRuntimeConfiguration().getExpiryPolicy().getExpiryForCreation(null, null));

        // Get Resource pool size for  policyCacheExternal
        Assert.assertEquals(1,
                policyCacheExternal.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size and unit for policyCacheExternal
        Assert.assertEquals(5000,
                policyCacheExternal.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());

        Assert.assertEquals(EntryUnit.ENTRIES,
                policyCacheExternal.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());
    }

    @Test
    public void test_cacheManagerJmsDestinationsFromExternalFile(@Mocked DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = true;

            domibusCacheDynamicExpiryPolicy.getExpiryForCreation(null, null);
            result = Duration.ofMinutes(10);

            domibusCacheDynamicExpiryPolicy.getExpiryForUpdate(null, null, null);
            result = Duration.ofMinutes(15);
        }};

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        org.ehcache.Cache<?, ?> jmsDestinationsCache = nativeManager.getCache("jmsDestinations", Object.class, Object.class);

        Assert.assertNotNull(policyCacheDefault);
        Assert.assertNotNull(jmsDestinationsCache);

        // Get expiry policy for jmsDestinations
        Assert.assertEquals(Duration.ofMinutes(3),
                jmsDestinationsCache.getRuntimeConfiguration().getExpiryPolicy().getExpiryForCreation(null, null));

        // Get Resource pool size for  jmsDestinationsCache
        Assert.assertEquals(1,
                jmsDestinationsCache.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size and unit for jmsDestinationsCache
        Assert.assertEquals(2000,
                jmsDestinationsCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());
        Assert.assertEquals(EntryUnit.ENTRIES,
                jmsDestinationsCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());
    }

    @Test
    public void test_cacheManagerLookupInfoFromExternalFile(@Mocked DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheDynamicExpiryPolicy.getExpiryForCreation(null, null);
            result = Duration.ofMinutes(10);

            domibusCacheDynamicExpiryPolicy.getExpiryForUpdate(null, null, null);
            result = Duration.ofMinutes(15);

            domibusCacheConfiguration.externalCacheFileExists();
            result = true;
        }};

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        org.ehcache.Cache<?, ?> lookupInfoCache = nativeManager.getCache("lookupInfo", Object.class, Object.class);

        Assert.assertNotNull(policyCacheDefault);
        Assert.assertNotNull(lookupInfoCache);

        // Get expiry policy for lookupInfoCache
        org.ehcache.expiry.ExpiryPolicy<?, ?> policyCacheExternalExpiry =
                lookupInfoCache.getRuntimeConfiguration().getExpiryPolicy();

        Assert.assertEquals(Duration.ofMinutes(10),
                policyCacheExternalExpiry.getExpiryForCreation(null, null));
        Assert.assertEquals(Duration.ofMinutes(15),
                policyCacheExternalExpiry.getExpiryForUpdate(null, null, null));

        // Get Resource pool size for  lookupInfoCache
        Assert.assertEquals(1,
                lookupInfoCache.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size and unit for lookupInfoCache
        Assert.assertEquals(5000,
                lookupInfoCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());
        Assert.assertEquals(EntryUnit.ENTRIES,
                lookupInfoCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());
    }

    @Test
    public void test_cacheManagerCrlByUrlFromExternalFile(@Mocked DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = true;

            domibusCacheDynamicExpiryPolicy.getExpiryForCreation(null, null);
            result = Duration.ofMinutes(10);

            domibusCacheDynamicExpiryPolicy.getExpiryForUpdate(null, null, null);
            result = Duration.ofMinutes(15);
        }};

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        org.ehcache.Cache<?, ?> crlByUrlCache = nativeManager.getCache("crlByUrl", Object.class, Object.class);

        Assert.assertNotNull(policyCacheDefault);
        Assert.assertNotNull(crlByUrlCache);

        // Get expiry policy for crlByUrlCache
        Assert.assertEquals(Duration.ofMinutes(2),
                crlByUrlCache.getRuntimeConfiguration().getExpiryPolicy().getExpiryForCreation(null, null));

        // Get Resource pool size for  crlByUrlCache
        Assert.assertEquals(2,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getResourceTypeSet().size());

        // Get heap size for crlByUrlCache
        Assert.assertEquals(10,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getSize());
        Assert.assertEquals(MemoryUnit.MB,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());

        // Get heap size for crlByUrlCache
        Assert.assertEquals(15,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.OFFHEAP).getSize());
        Assert.assertEquals(MemoryUnit.MB,
                crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.HEAP).getUnit());
    }

    @Test
    public void test_cacheManagerNoExternalFilePresent() throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = false;
        }};

        //tested method
        org.springframework.cache.CacheManager cacheManager = domibusCacheConfiguration.cacheManager();

        Assert.assertNotNull(cacheManager.getCache("policyCacheDefault"));
        Assert.assertNotNull(cacheManager.getCache("jmsDestinations"));
        Assert.assertNull(cacheManager.getCache("policyCacheExternal"));
    }


    @Test
    public void test_mergeExternalCacheConfiguration(@Mocked javax.cache.CacheManager defaultCacheManager,
                                                     @Mocked javax.cache.CacheManager externalCacheManager,
                                                     @Mocked CachingProvider cachingProvider) {

        domibusCacheConfiguration.mergeExternalCacheConfiguration(cachingProvider, defaultCacheManager);

        new FullVerifications(domibusCacheConfiguration) {{
            cachingProvider.getCacheManager((URI) any, (ClassLoader) any);

            domibusCacheConfiguration.overridesDefaultCache(defaultCacheManager, externalCacheManager);
        }};
    }

    @Test
    public void test_overridesDefaultCache(@Mocked javax.cache.CacheManager defaultCacheManager,
                                           @Mocked javax.cache.CacheManager externalCacheManager,
                                           @Mocked org.ehcache.CacheManager defaultEhCacheManager,
                                           @Mocked org.ehcache.Cache<?, ?> configurationEhCache1,
                                           @Mocked org.ehcache.Cache<?, ?> configurationEhCache2) {

        new Expectations(domibusCacheConfiguration) {{
            externalCacheManager.getCacheNames();
            result = new String[]{"cache1", "cache2"};

            externalCacheManager.getCache("cache1").unwrap(org.ehcache.Cache.class);
            result = configurationEhCache1;

            externalCacheManager.getCache("cache2").unwrap(org.ehcache.Cache.class);
            result = configurationEhCache2;

            defaultCacheManager.unwrap(org.ehcache.CacheManager.class);
            result = defaultEhCacheManager;
        }};

        domibusCacheConfiguration.overridesDefaultCache(defaultCacheManager, externalCacheManager);

        new Verifications() {{
            defaultCacheManager.destroyCache("cache1");
            defaultCacheManager.destroyCache("cache2");

            List<String> cacheNamesActual = new ArrayList<>();
            defaultEhCacheManager.createCache(withCapture(cacheNamesActual), (org.ehcache.config.CacheConfiguration) any);
            Assert.assertTrue(cacheNamesActual.size() == 2);
        }};
    }

    @Test
    public void test_addPluginsCacheConfiguration(@Mocked javax.cache.CacheManager cacheManager,
                                                  @Mocked javax.cache.CacheManager cacheManagerPlugins,
                                                  @Mocked Resource pluginDefaultFile,
                                                  @Mocked Resource pluginFile,
                                                  @Mocked CachingProvider cachingProvider) {
        final String pluginsConfigLocation = "/data/tomcat/domibus/conf/plugins/config";
        final String extensionsConfigLocation = "/data/tomcat/domibus/conf/extensions/config";

        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.readPluginEhcacheFiles(anyString);
            result = Collections.singletonList(pluginDefaultFile);

            domibusCacheConfiguration.readPluginEhcacheFiles(anyString);
            result = Collections.singletonList(pluginFile);

            cachingProvider.getCacheManager();
            result = cacheManagerPlugins;

            cacheManagerPlugins.getCacheNames();
            result = new String[]{"cache1", "cache2", "cache3"};

        }};

        domibusCacheConfiguration.addPluginsCacheConfiguration(cachingProvider, cacheManager, pluginsConfigLocation, extensionsConfigLocation);

        new FullVerifications(domibusCacheConfiguration) {{
            List<Resource> resourceParams = new ArrayList<>();
            domibusCacheConfiguration.applyPluginCacheConfig(cachingProvider, cacheManagerPlugins, withCapture(resourceParams));
            Assert.assertEquals(4, resourceParams.size());

            List<String> cacheNamesActual = new ArrayList<>();
            cacheManager.createCache(withCapture(cacheNamesActual), (Configuration) any);
            Assert.assertEquals(3, cacheNamesActual.size());
        }};
    }

}
