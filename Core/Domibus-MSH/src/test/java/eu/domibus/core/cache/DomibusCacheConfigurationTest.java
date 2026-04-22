package eu.domibus.core.cache;

import eu.domibus.core.property.DomibusConfigLocationProvider;
import eu.domibus.core.spring.DomibusApplicationInitializerHelper;
import mockit.*;
import mockit.integration.junit5.JMockitExtension;
import org.ehcache.config.ResourceType;
import org.ehcache.config.units.EntryUnit;
import org.ehcache.config.units.MemoryUnit;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.cache.jcache.JCacheCacheManager;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;

import javax.cache.configuration.Configuration;
import javax.cache.spi.CachingProvider;
import java.io.File;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * @author Cosmin Baciu
 * @author Catalin Enache
 * @since 4.0
 */
@ExtendWith(JMockitExtension.class)
public class DomibusCacheConfigurationTest {

    @Tested
    DomibusCacheConfiguration domibusCacheConfiguration;

    private void prepareTestEhCacheFiles() {
        ReflectionTestUtils.setField(domibusCacheConfiguration, "defaultEhCacheFile", "config/ehcache/ehcache-default-test.xml");
        ReflectionTestUtils.setField(domibusCacheConfiguration, "cacheLocation", "target/cacheLocation");
    }

    @BeforeEach
    public void init() throws Exception {
        final File domibusConfigLocation = new File("target/test-classes/");
        final String absolutePath = domibusConfigLocation.getAbsolutePath();
        final String overwriteCacheLocation = "target/test-classes/config/ehcache/ehcache-overwrite-test.xml";

        new Expectations() {{
            new MockUp<DomibusConfigLocationProvider>() {
                @Mock
                public String getDomibusConfigLocation() {
                    return absolutePath;
                }
            };
            new MockUp<DomibusApplicationInitializerHelper>() {
                @Mock
                public String getExternalEhCacheFileLocation() {
                    return overwriteCacheLocation;

                }
            };
        }};
    }

    @Test
    public void test_cacheManagerExternalFilePresent() throws Exception {

        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = true;
        }};

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        org.ehcache.Cache<?, ?> policyCacheExternal = nativeManager.getCache("policyCacheExternal", Object.class, Object.class);

        Assertions.assertNotNull(policyCacheDefault);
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

    @Test
    public void test_cacheManagerJmsDestinationsFromExternalFile(@Mocked DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = true;
        }};

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        org.ehcache.Cache<?, ?> jmsDestinationsCache = nativeManager.getCache("jmsDestinations", Object.class, Object.class);

        Assertions.assertNotNull(policyCacheDefault);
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

        Assertions.assertNotNull(policyCacheDefault);
        Assertions.assertNotNull(lookupInfoCache);

        // Get expiry policy for lookupInfoCache
        org.ehcache.expiry.ExpiryPolicy<?, ?> policyCacheExternalExpiry =
                lookupInfoCache.getRuntimeConfiguration().getExpiryPolicy();

        Assertions.assertEquals(Duration.ofMinutes(10),
                policyCacheExternalExpiry.getExpiryForCreation(null, null));
        Assertions.assertEquals(Duration.ofMinutes(15),
                policyCacheExternalExpiry.getExpiryForUpdate(null, null, null));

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
    public void test_cacheManagerCrlByUrlFromExternalFile(@Mocked DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = true;
        }};

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        org.ehcache.CacheManager nativeManager = cacheManager.getCacheManager().unwrap(org.ehcache.CacheManager.class);
        org.ehcache.Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        org.ehcache.Cache<?, ?> crlByUrlCache = nativeManager.getCache("crlByUrl", Object.class, Object.class);

        Assertions.assertNotNull(policyCacheDefault);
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
    public void test_cacheManagerNoExternalFilePresent() throws Exception {
        prepareTestEhCacheFiles();
        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.externalCacheFileExists();
            result = false;
        }};

        //tested method
        org.springframework.cache.CacheManager cacheManager = domibusCacheConfiguration.cacheManager();

        Assertions.assertNotNull(cacheManager.getCache("policyCacheDefault"));
        Assertions.assertNotNull(cacheManager.getCache("jmsDestinations"));
        Assertions.assertNull(cacheManager.getCache("policyCacheExternal"));
    }

    @Test
    public void test_mergeExternalCacheConfiguration(@Injectable javax.cache.CacheManager defaultCacheManager,
                                                     @Injectable javax.cache.CacheManager externalCacheManager,
                                                     @Injectable CachingProvider cachingProvider) {

        domibusCacheConfiguration.mergeExternalCacheConfiguration(cachingProvider, defaultCacheManager);

        new FullVerifications(domibusCacheConfiguration) {{
            cachingProvider.getCacheManager((URI) any, (ClassLoader) any);

            domibusCacheConfiguration.overridesDefaultCache(defaultCacheManager, externalCacheManager);
        }};
    }

    @Test
    public void test_overridesDefaultCache(@Injectable javax.cache.CacheManager defaultCacheManager,
                                           @Injectable javax.cache.CacheManager externalCacheManager,
                                           @Injectable org.ehcache.CacheManager defaultEhCacheManager,
                                           @Injectable org.ehcache.Cache<?, ?> configurationEhCache1,
                                           @Injectable org.ehcache.Cache<?, ?> configurationEhCache2) {
        new Expectations(domibusCacheConfiguration) {{
            defaultCacheManager.getCacheNames();
            result = new String[]{"cache1", "cache2"};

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
            Assertions.assertEquals(2, cacheNamesActual.size());
        }};
    }

    @Test
    public void test_addPluginsCacheConfiguration(@Injectable javax.cache.CacheManager cacheManager,
                                                  @Injectable javax.cache.CacheManager cacheManagerPlugins,
                                                  @Injectable javax.cache.Cache<Object, Object> pluginSourceCache,
                                                  @Injectable org.ehcache.Cache<Object, Object> pluginEhcache,
                                                  @Injectable org.ehcache.config.CacheRuntimeConfiguration<Object, Object> pluginEhcacheConfiguration,
                                                  @Injectable org.ehcache.expiry.ExpiryPolicy<Object, Object> pluginExpiryPolicy,
                                                  @Injectable org.ehcache.CacheManager nativeEhcacheManager,
                                                  @Injectable Resource pluginDefaultFile,
                                                  @Injectable Resource pluginFile,
                                                  @Injectable CachingProvider cachingProvider) {
        final String pluginsConfigLocation = "/data/tomcat/domibus/conf/plugins/config";
        final String extensionsConfigLocation = "/data/tomcat/domibus/conf/extensions/config";

        new Expectations(domibusCacheConfiguration) {{
            domibusCacheConfiguration.readPluginEhcacheFiles(anyString);
            result = Collections.singletonList(pluginDefaultFile);

            domibusCacheConfiguration.readPluginEhcacheFiles(anyString);
            result = Collections.singletonList(pluginDefaultFile);

            domibusCacheConfiguration.readPluginEhcacheFiles(anyString);
            result = Collections.singletonList(pluginFile);

            domibusCacheConfiguration.readPluginEhcacheFiles(anyString);
            result = Collections.singletonList(pluginFile);

            cachingProvider.getCacheManager();
            result = cacheManagerPlugins;

            cacheManagerPlugins.getCacheNames();
            result = new String[]{"cache1", "cache2", "cache3"};

            cacheManager.getCacheNames();
            result = new String[0];

            cacheManagerPlugins.getCache("cache1");
            result = pluginSourceCache;

            pluginSourceCache.unwrap(org.ehcache.Cache.class);
            result = pluginEhcache;

            pluginEhcache.getRuntimeConfiguration();
            result = pluginEhcacheConfiguration;

            pluginEhcacheConfiguration.getExpiryPolicy();
            result = pluginExpiryPolicy;

            pluginExpiryPolicy.getExpiryForCreation(null, null);
            result = null;

            pluginExpiryPolicy.getExpiryForUpdate(null, null, null);
            result = null;

            cacheManager.unwrap(org.ehcache.CacheManager.class);
            result = nativeEhcacheManager;
        }};

        domibusCacheConfiguration.addPluginsCacheConfiguration(cachingProvider, cacheManager, pluginsConfigLocation, extensionsConfigLocation);

        new FullVerifications(domibusCacheConfiguration) {{
            List<Resource> resourceParams = new ArrayList<>();
            domibusCacheConfiguration.applyPluginCacheConfig(cachingProvider, cacheManagerPlugins, withCapture(resourceParams));
            Assertions.assertEquals(4, resourceParams.size());

            List<String> cacheNamesActual = new ArrayList<>();
            nativeEhcacheManager.createCache(withCapture(cacheNamesActual), pluginEhcacheConfiguration);
            Assertions.assertEquals(3, cacheNamesActual.size());
        }};
    }

}