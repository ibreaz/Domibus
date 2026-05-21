package eu.domibus.core.cache;

import eu.domibus.core.property.DomibusConfigLocationProvider;
import eu.domibus.core.spring.DomibusApplicationInitializerHelper;
import org.ehcache.Cache;
import org.ehcache.CacheManager;
import org.ehcache.config.CacheRuntimeConfiguration;
import org.ehcache.config.ResourceType;
import org.ehcache.config.units.EntryUnit;
import org.ehcache.config.units.MemoryUnit;
import org.ehcache.expiry.ExpiryPolicy;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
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

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @author Catalin Enache
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusCacheConfigurationTest {

    @InjectMocks
    DomibusCacheConfiguration domibusCacheConfiguration;

    private void prepareTestEhCacheFiles() {
        ReflectionTestUtils.setField(domibusCacheConfiguration, "defaultEhCacheFile", "config/ehcache/ehcache-default-test.xml");
        ReflectionTestUtils.setField(domibusCacheConfiguration, "cacheLocation", "target/cacheLocation");
    }

    @BeforeEach
    public void init() throws Exception {
        DomibusApplicationInitializerHelper mockDomibusApplicationInitializerHelper = mock(DomibusApplicationInitializerHelper.class, CALLS_REAL_METHODS);
//        doAnswer(invocation -> overwriteCacheLocation).when(mockDomibusApplicationInitializerHelper).getExternalEhCacheFileLocation();
//        try (MockedStatic mockStaticDomibusConfigLocationProvider = mockStatic(DomibusConfigLocationProvider.class); MockedConstruction mockConsDomibusApplicationInitializerHelper = mockConstructionWithAnswer(DomibusApplicationInitializerHelper.class, delegatesTo(mockDomibusApplicationInitializerHelper))) {
//            mockStaticDomibusConfigLocationProvider.when(() -> DomibusConfigLocationProvider.getDomibusConfigLocation()).thenAnswer(invocation -> absolutePath);
//            mockStaticDomibusConfigLocationProvider.when(() -> DomibusConfigLocationProvider.getTempDomibusConfigDirectory()).thenCallRealMethod();
//            mockStaticDomibusConfigLocationProvider.when(() -> DomibusConfigLocationProvider.getDefaultDomibusConfigLocation()).thenCallRealMethod();
//            mockStaticDomibusConfigLocationProvider.when(() -> DomibusConfigLocationProvider.doGetDomibusLocation()).thenCallRealMethod();
//            final File domibusConfigLocation = new File("target/test-classes/");
//            final String absolutePath = domibusConfigLocation.getAbsolutePath();
//            final String overwriteCacheLocation = "target/test-classes/config/ehcache/ehcache-overwrite-test.xml";
//        }
    }

    @Test
    public void test_cacheManagerExternalFilePresent() throws Exception {

        prepareTestEhCacheFiles();

        when(domibusCacheConfiguration.externalCacheFileExists()).thenReturn(true);

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        CacheManager nativeManager = cacheManager.getCacheManager().unwrap(CacheManager.class);
        Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        Cache<?, ?> policyCacheExternal = nativeManager.getCache("policyCacheExternal", Object.class, Object.class);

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
    public void test_cacheManagerJmsDestinationsFromExternalFile(@Mock DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        when(domibusCacheConfiguration.externalCacheFileExists()).thenReturn(true);

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        CacheManager nativeManager = cacheManager.getCacheManager().unwrap(CacheManager.class);
        Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        Cache<?, ?> jmsDestinationsCache = nativeManager.getCache("jmsDestinations", Object.class, Object.class);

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
    public void test_cacheManagerLookupInfoFromExternalFile(@Mock DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        when(domibusCacheDynamicExpiryPolicy.getExpiryForCreation(null, null)).thenReturn(Duration.ofMinutes(10));
        when(domibusCacheDynamicExpiryPolicy.getExpiryForUpdate(null, null, null)).thenReturn(Duration.ofMinutes(15));
        when(domibusCacheConfiguration.externalCacheFileExists()).thenReturn(true);

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        CacheManager nativeManager = cacheManager.getCacheManager().unwrap(CacheManager.class);
        Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        Cache<?, ?> lookupInfoCache = nativeManager.getCache("lookupInfo", Object.class, Object.class);

        Assertions.assertNotNull(policyCacheDefault);
        Assertions.assertNotNull(lookupInfoCache);

        // Get expiry policy for lookupInfoCache
        ExpiryPolicy<?, ?> policyCacheExternalExpiry =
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
    public void test_cacheManagerCrlByUrlFromExternalFile(@Mock DomibusCacheDynamicExpiryPolicy domibusCacheDynamicExpiryPolicy) throws Exception {
        prepareTestEhCacheFiles();
        when(domibusCacheConfiguration.externalCacheFileExists()).thenReturn(true);

        //tested method
        JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager();

        // Unwrap to Ehcache manager
        CacheManager nativeManager = cacheManager.getCacheManager().unwrap(CacheManager.class);
        Cache<?, ?> policyCacheDefault = nativeManager.getCache("policyCacheDefault", Object.class, Object.class);
        Cache<?, ?> crlByUrlCache = nativeManager.getCache("crlByUrl", Object.class, Object.class);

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
        when(domibusCacheConfiguration.externalCacheFileExists()).thenReturn(false);

        //tested method
        org.springframework.cache.CacheManager cacheManager = domibusCacheConfiguration.cacheManager();

        Assertions.assertNotNull(cacheManager.getCache("policyCacheDefault"));
        Assertions.assertNotNull(cacheManager.getCache("jmsDestinations"));
        Assertions.assertNull(cacheManager.getCache("policyCacheExternal"));
    }

    @Test
    public void test_mergeExternalCacheConfiguration(@Mock javax.cache.CacheManager defaultCacheManager,
            @Mock javax.cache.CacheManager externalCacheManager,
            @Mock CachingProvider cachingProvider) {

        domibusCacheConfiguration.mergeExternalCacheConfiguration(cachingProvider, defaultCacheManager);
        verify(cachingProvider).getCacheManager(any(URI.class), any(ClassLoader.class));

        verify(domibusCacheConfiguration).overridesDefaultCache(defaultCacheManager, externalCacheManager);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_overridesDefaultCache(@Mock javax.cache.CacheManager defaultCacheManager,
            @Mock javax.cache.CacheManager externalCacheManager,
            @Mock CacheManager defaultEhCacheManager,
            @Mock Cache<?, ?> configurationEhCache1,
            @Mock Cache<?, ?> configurationEhCache2) {

        when(defaultCacheManager.unwrap(CacheManager.class)).thenReturn(defaultEhCacheManager);

        domibusCacheConfiguration.overridesDefaultCache(defaultCacheManager, externalCacheManager);

        List<String> cacheNamesActual = new ArrayList<>();
        Assertions.assertEquals(2, cacheNamesActual.size());
        verify(defaultCacheManager).destroyCache("cache1");
        verify(defaultCacheManager).destroyCache("cache2");
//        verify(defaultEhCacheManager).createCache(eq(withCapture(cacheNamesActual)), any());
    }

    @Test
    public void test_addPluginsCacheConfiguration(@Mock javax.cache.CacheManager cacheManager,
            @Mock javax.cache.CacheManager cacheManagerPlugins,
            @Mock javax.cache.Cache<Object, Object> pluginSourceCache,
            @Mock Cache<Object, Object> pluginEhcache,
            @Mock CacheRuntimeConfiguration<Object, Object> pluginEhcacheConfiguration,
            @Mock ExpiryPolicy<Object, Object> pluginExpiryPolicy,
            @Mock CacheManager nativeEhcacheManager,
            @Mock Resource pluginDefaultFile,
            @Mock Resource pluginFile,
            @Mock CachingProvider cachingProvider) {
        final String pluginsConfigLocation = "/data/tomcat/domibus/conf/plugins/config";
        final String extensionsConfigLocation = "/data/tomcat/domibus/conf/extensions/config";
        when(domibusCacheConfiguration.readPluginEhcacheFiles(anyString())).thenReturn(Collections.singletonList(pluginDefaultFile));
        when(domibusCacheConfiguration.readPluginEhcacheFiles(anyString())).thenReturn(Collections.singletonList(pluginDefaultFile));
        when(domibusCacheConfiguration.readPluginEhcacheFiles(anyString())).thenReturn(Collections.singletonList(pluginFile));
        when(domibusCacheConfiguration.readPluginEhcacheFiles(anyString())).thenReturn(Collections.singletonList(pluginFile));
        when(cachingProvider.getCacheManager()).thenReturn(cacheManagerPlugins);
        when(cacheManagerPlugins.getCache("cache1")).thenReturn(pluginSourceCache);
        when(pluginSourceCache.unwrap(Cache.class)).thenReturn(pluginEhcache);
        when(pluginEhcache.getRuntimeConfiguration()).thenReturn(pluginEhcacheConfiguration);
//        when(pluginEhcacheConfiguration.getExpiryPolicy()).thenReturn(pluginExpiryPolicy);
        when(pluginExpiryPolicy.getExpiryForCreation(null, null)).thenReturn(null);
        when(pluginExpiryPolicy.getExpiryForUpdate(null, null, null)).thenReturn(null);
        when(cacheManager.unwrap(CacheManager.class)).thenReturn(nativeEhcacheManager);

        domibusCacheConfiguration.addPluginsCacheConfiguration(cachingProvider, cacheManager, pluginsConfigLocation, extensionsConfigLocation);
        List<Resource> resourceParams = new ArrayList<>();
        Assertions.assertEquals(4, resourceParams.size());

        List<String> cacheNamesActual = new ArrayList<>();
        Assertions.assertEquals(3, cacheNamesActual.size());
//        verify(domibusCacheConfiguration).applyPluginCacheConfig(cachingProvider, cacheManagerPlugins, withCapture(resourceParams));
//        verify(nativeEhcacheManager).createCache(withCapture(cacheNamesActual), pluginEhcacheConfiguration);
    }

}