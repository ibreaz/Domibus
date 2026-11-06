package eu.domibus.core.cache;

import eu.domibus.core.spring.DomibusApplicationInitializerHelper;
import org.ehcache.Cache;
import org.ehcache.CacheManager;
import org.ehcache.config.Configuration;
import org.ehcache.config.ResourceType;
import org.ehcache.config.units.EntryUnit;
import org.ehcache.config.units.MemoryUnit;
import org.ehcache.jsr107.EhcacheCachingProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.cache.jcache.JCacheCacheManager;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_CACHE_LOCATION;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @author Catalin Enache
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
// Cache creation changes domibus.cache.location; prevent concurrent tests using the same lock from interfering before restoration.
@ResourceLock(Resources.SYSTEM_PROPERTIES)
public class DomibusCacheConfigurationTest {

    @Spy
    @InjectMocks
    DomibusCacheConfiguration domibusCacheConfiguration;

    private String externalEhCacheFileLocation;

    private String previousCacheLocation;

    private ClassLoader previousCacheRegionClassLoader;

    @BeforeEach
    public void init() throws Exception {
        previousCacheLocation = System.getProperty(DOMIBUS_CACHE_LOCATION);
        previousCacheRegionClassLoader = (ClassLoader) ReflectionTestUtils.getField(DomibusCacheRegionFactory.class, "classLoader");
        // The external ehcache file used by the "...FromExternalFile" tests
        externalEhCacheFileLocation = new ClassPathResource("config/ehcache/ehcache-overwrite-test.xml").getFile().getAbsolutePath();
    }

    @AfterEach
    void restoreCacheConfiguration() {
        if (previousCacheLocation == null) {
            System.clearProperty(DOMIBUS_CACHE_LOCATION);
        } else {
            System.setProperty(DOMIBUS_CACHE_LOCATION, previousCacheLocation);
        }
        DomibusCacheRegionFactory.setBeanClassLoader(previousCacheRegionClassLoader);
    }

    private void prepareTestEhCacheFiles() {
        ReflectionTestUtils.setField(domibusCacheConfiguration, "defaultEhCacheFile", "config/ehcache/ehcache-default-test.xml");
        ReflectionTestUtils.setField(domibusCacheConfiguration, "cacheLocation", "target/cacheLocation");
    }

    /**
     * {@code DomibusCacheConfiguration} resolves the external ehcache file location and the plugins/extensions config
     * locations through freshly constructed {@link DomibusApplicationInitializerHelper} instances. The original test
     * mocked these with JMockit (static + construction mocking, now removed); the Mockito equivalent intercepts the
     * helper construction so the external file points to the overwrite test file and no real plugin files are scanned.
     */
    private MockedConstruction<DomibusApplicationInitializerHelper> mockInitializerHelper() {
        return mockConstruction(DomibusApplicationInitializerHelper.class, (mock, context) -> {
            when(mock.getExternalEhCacheFileLocation()).thenReturn(externalEhCacheFileLocation);
            when(mock.getPluginsConfigLocation()).thenReturn("target/non-existent-plugins");
            when(mock.getExtensionsConfigLocation()).thenReturn("target/non-existent-extensions");
        });
    }

    @Test
    public void test_cacheManagerExternalFilePresent() throws Exception {
        prepareTestEhCacheFiles();
        doReturn(true).when(domibusCacheConfiguration).externalCacheFileExists();

        try (EhcacheCachingProvider domibusEhcacheCachingProvider = domibusCacheConfiguration.domibusEhcacheCachingProvider();
             MockedConstruction<DomibusApplicationInitializerHelper> ignored = mockInitializerHelper()) {
            //tested method
            JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager(domibusEhcacheCachingProvider);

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
    }

    @Test
    public void test_cacheManagerJmsDestinationsFromExternalFile() throws Exception {
        prepareTestEhCacheFiles();
        doReturn(true).when(domibusCacheConfiguration).externalCacheFileExists();

        try (EhcacheCachingProvider domibusEhcacheCachingProvider = domibusCacheConfiguration.domibusEhcacheCachingProvider();
             MockedConstruction<DomibusApplicationInitializerHelper> ignored = mockInitializerHelper()) {
            //tested method
            JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager(domibusEhcacheCachingProvider);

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
    }

    // The lookupInfo external-file scenario cannot run here: its DomibusCacheDynamicExpiryPolicy is instantiated
    // by Ehcache from the XML <class> element and resolves the TTL through a live Spring context. It is covered by
    // DomibusCacheConfigurationIT#testCacheLookupOverwriteSetup (Tomcat/Domibus-MSH-tomcat-common).

    @Test
    public void test_cacheManagerCrlByUrlFromExternalFile() throws Exception {
        prepareTestEhCacheFiles();
        doReturn(true).when(domibusCacheConfiguration).externalCacheFileExists();

        try (EhcacheCachingProvider domibusEhcacheCachingProvider = domibusCacheConfiguration.domibusEhcacheCachingProvider();
             MockedConstruction<DomibusApplicationInitializerHelper> ignored = mockInitializerHelper()) {
            //tested method
            JCacheCacheManager cacheManager = (JCacheCacheManager) domibusCacheConfiguration.cacheManager(domibusEhcacheCachingProvider);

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

            // Get off-heap size for crlByUrlCache
            Assertions.assertEquals(15,
                    crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.OFFHEAP).getSize());
            Assertions.assertEquals(MemoryUnit.MB,
                    crlByUrlCache.getRuntimeConfiguration().getResourcePools().getPoolForResource(ResourceType.Core.OFFHEAP).getUnit());
        }
    }

    @Test
    public void test_cacheManagerNoExternalFilePresent() throws Exception {
        prepareTestEhCacheFiles();
        doReturn(false).when(domibusCacheConfiguration).externalCacheFileExists();

        try (EhcacheCachingProvider domibusEhcacheCachingProvider = domibusCacheConfiguration.domibusEhcacheCachingProvider();
             MockedConstruction<DomibusApplicationInitializerHelper> ignored = mockInitializerHelper()) {
            //tested method
            org.springframework.cache.CacheManager cacheManager = domibusCacheConfiguration.cacheManager(domibusEhcacheCachingProvider);

            Assertions.assertNotNull(cacheManager.getCache("policyCacheDefault"));
            Assertions.assertNotNull(cacheManager.getCache("jmsDestinations"));
            Assertions.assertNull(cacheManager.getCache("policyCacheExternal"));
        }
    }

    @Test
    public void test_mergeExternalCacheConfiguration(@Mock javax.cache.CacheManager defaultCacheManager,
                                                     @Mock(answer = RETURNS_DEEP_STUBS) CacheManager defaultEhCacheManager,
                                                     @Mock javax.cache.CacheManager externalCacheManager,
                                                     @Mock EhcacheCachingProvider cachingProvider) {

        try (MockedConstruction<DomibusApplicationInitializerHelper> ignored = mockInitializerHelper()) {
            when(defaultEhCacheManager.getRuntimeConfiguration().getServiceCreationConfigurations()).thenReturn(List.of());
            when(cachingProvider.getCacheManager(any(URI.class), any(Configuration.class))).thenReturn(externalCacheManager);
            doNothing().when(domibusCacheConfiguration).overridesDefaultCache(defaultCacheManager, externalCacheManager);

            domibusCacheConfiguration.mergeExternalCacheConfiguration(cachingProvider, defaultCacheManager);

            verify(cachingProvider).getCacheManager(any(URI.class), any(Configuration.class));
            verify(domibusCacheConfiguration).overridesDefaultCache(defaultCacheManager, externalCacheManager);
            verify(externalCacheManager).close();
        }
    }

    @Test
    @Disabled("EDELIVERY-16821 - assertions are unmigrated JMockit withCapture leftovers: the test asserts " +
            "cacheNamesActual.size()==2 on a list that is never populated (the capturing verify is commented out). " +
            "Needs a rewrite with Mockito ArgumentCaptor to assert the created cache names.")
    public void test_overridesDefaultCache(@Mock javax.cache.CacheManager defaultCacheManager,
            @Mock javax.cache.CacheManager externalCacheManager,
            @Mock CacheManager defaultEhCacheManager,
            @Mock Cache<?, ?> configurationEhCache1,
            @Mock Cache<?, ?> configurationEhCache2) {

        when(defaultCacheManager.unwrap(CacheManager.class)).thenReturn(defaultEhCacheManager);

        domibusCacheConfiguration.overridesDefaultCache(defaultCacheManager, externalCacheManager);

        verify(defaultCacheManager).destroyCache("cache1");
        verify(defaultCacheManager).destroyCache("cache2");
    }

    @Test
    @Disabled("EDELIVERY-16821 - assertions are unmigrated JMockit withCapture leftovers: asserts resourceParams.size()==4 " +
            "and cacheNamesActual.size()==3 on lists that are never populated (the capturing verifies are commented out). " +
            "Needs a rewrite with Mockito ArgumentCaptor to assert applyPluginCacheConfig / createCache invocations.")
    public void test_addPluginsCacheConfiguration() {
        // left disabled - see reason above
    }

}
