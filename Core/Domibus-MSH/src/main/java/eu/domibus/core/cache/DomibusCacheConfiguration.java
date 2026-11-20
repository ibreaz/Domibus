package eu.domibus.core.cache;

import eu.domibus.api.cache.DomibusCacheException;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.common.DomibusCacheConstants;
import eu.domibus.core.spring.DomibusApplicationInitializerHelper;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.validation.constraints.NotNull;
import org.apache.commons.collections4.CollectionUtils;
import org.ehcache.impl.config.persistence.CacheManagerPersistenceConfiguration;
import org.ehcache.impl.config.persistence.DefaultPersistenceConfiguration;
import org.ehcache.jsr107.EhcacheCachingProvider;
import org.ehcache.spi.service.ServiceCreationConfiguration;
import org.ehcache.xml.XmlConfiguration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.jcache.JCacheCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import javax.cache.CacheManager;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static eu.domibus.api.exceptions.DomibusCoreErrorCode.DOM_016;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_CACHE_LOCATION;


/**
 * @author Cosmin Baciu
 * @author Catalin Enache
 * @since 4.0
 */
@Configuration
@EnableCaching
public class DomibusCacheConfiguration {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusCacheConfiguration.class);

    public static final String CONFIG_EHCACHE_EHCACHE_DEFAULT_XML = "config/ehcache/ehcache-default.xml";

    @Value("${" + DOMIBUS_CACHE_LOCATION + "}")
    private String cacheLocation;

    protected String defaultEhCacheFile = CONFIG_EHCACHE_EHCACHE_DEFAULT_XML;

    /** Owns the caches so Spring releases their persistence locks even when context initialization fails. */
    @Bean(destroyMethod = "close")
    public EhcacheCachingProvider domibusEhcacheCachingProvider() {
        return new EhcacheCachingProvider();
    }

    @Primary //in a cluster deployment, we have two cache managers(EhCache and Hazelcast); EhCache is the default cache manager
    @Bean(name = DomibusCacheConstants.CACHE_MANAGER)
    public org.springframework.cache.CacheManager cacheManager(
            @Qualifier("domibusEhcacheCachingProvider") EhcacheCachingProvider domibusEhcacheCachingProvider) throws Exception {
        System.setProperty(DOMIBUS_CACHE_LOCATION, cacheLocation);
        ClassLoader classLoader = getClass().getClassLoader();
        DomibusCacheRegionFactory.setBeanClassLoader(classLoader); // this is needed when using Ehcache caching provider for second level cache

        //default cache
        final ClassPathResource classPathResource = new ClassPathResource(defaultEhCacheFile);

        URL cacheConfigurationUrl = classPathResource.getURL();
        URI cacheConfigurationUri = cacheConfigurationUrl.toURI();
        CacheManager cacheManager = domibusEhcacheCachingProvider.getCacheManager(cacheConfigurationUri, classLoader);

        //external cache file
        if (externalCacheFileExists()) {
            mergeExternalCacheConfiguration(domibusEhcacheCachingProvider, cacheManager);
        }

        DomibusApplicationInitializerHelper domibusApplicationInitializerHelper = new DomibusApplicationInitializerHelper();
        final String pluginsConfigLocation = domibusApplicationInitializerHelper.getPluginsConfigLocation();
        final String extensionsConfigLocation = domibusApplicationInitializerHelper.getExtensionsConfigLocation();

        //plugins
        addPluginsCacheConfiguration(domibusEhcacheCachingProvider, cacheManager, pluginsConfigLocation, extensionsConfigLocation);

        return new JCacheCacheManager(cacheManager);
    }

    protected boolean externalCacheFileExists() {
        final String externalEhCacheFile = getTempExternalEhCacheFileLocation();

        return new File(externalEhCacheFile).exists();
    }

    private String getTempExternalEhCacheFileLocation() {
        DomibusApplicationInitializerHelper domibusApplicationInitializerHelper = new DomibusApplicationInitializerHelper();
        return domibusApplicationInitializerHelper.getExternalEhCacheFileLocation();
    }

    /**
     * Get the configuration defined in the external ehcache.xml file and merge it into the default ehcache-default.xml configuration.
     * Any existing cache entry is overridden, otherwise a new cache entry is created.
     *
     * @param provider
     * @param cacheManager
     */
    protected void mergeExternalCacheConfiguration(EhcacheCachingProvider provider, CacheManager cacheManager) {
        String externalEhCacheFile = getTempExternalEhCacheFileLocation();

        LOG.debug("External ehCache file exists [{}]. Overriding the default ehCache configuration", externalEhCacheFile);

        //external cache file
        CacheManager cacheManagerExternal = getTemporaryCacheManager(provider, new File(externalEhCacheFile).toURI(), getClass().getClassLoader());

        overridesDefaultCache(cacheManager, cacheManagerExternal);
        cacheManagerExternal.close();
    }

    /**
     * Adds plugins ehcache config files (both default-ehcache.xml and ehcache.xml)
     *
     * @param cacheManager          Domibus core cache Manager
     * @param pluginsConfigLocation plugins config location
     */
    protected void addPluginsCacheConfiguration(EhcacheCachingProvider cachingProvider, CacheManager cacheManager,
                                                final String pluginsConfigLocation, final String extensionsConfigLocation) {
        List<Resource> pluginDefaultEhcacheList = new ArrayList<>();
        pluginDefaultEhcacheList.addAll(readPluginEhcacheFiles("classpath*:config/ehcache/*-plugin-default-ehcache.xml"));
        pluginDefaultEhcacheList.addAll(readPluginEhcacheFiles("classpath*:config/ehcache/*-extension-default-ehcache.xml"));

        List<Resource> pluginEhcacheList = new ArrayList<>();
        pluginEhcacheList.addAll(readPluginEhcacheFiles("file:///" + pluginsConfigLocation + "/*-plugin-ehcache.xml"));
        pluginEhcacheList.addAll(readPluginEhcacheFiles("file:///" + extensionsConfigLocation + "/*-extension-ehcache.xml"));

        if (CollectionUtils.isEmpty(pluginDefaultEhcacheList) && CollectionUtils.isEmpty(pluginEhcacheList)) {
            LOG.debug("no ehcache config files found for plugins");
            return;
        }

        //create a new cache
        CacheManager cacheManagerPlugins = cachingProvider.getCacheManager();

        //default ehcache files
        pluginDefaultEhcacheList.forEach(resource -> applyPluginCacheConfig(cachingProvider, cacheManagerPlugins, resource));

        //ehcache files
        pluginEhcacheList.forEach(resource -> applyPluginCacheConfig(cachingProvider, cacheManagerPlugins, resource));

        //add to Domibus cache
        List<String> cacheNamesToAdd = listExistingCacheNames(cacheManagerPlugins);
        if (CollectionUtils.isEmpty(cacheNamesToAdd)) {
            LOG.debug("no ehcache caches will be merged for plugins");
            return;
        }
        List<String> listOfExistingCacheNames = listExistingCacheNames(cacheManager);
        for (String cacheName : cacheNamesToAdd) {
            if (listOfExistingCacheNames.contains(cacheName)) {
                final String errorMessage = "Plugin cache \"" + cacheName + "\" already exists in Domibus";
                throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, errorMessage);
            }
            copyCache(cacheManager, cacheManagerPlugins, cacheName);
        }
    }


    /**
     * Retrieves the location of default-ehcache.xml and ehcache.xml files
     *
     * @param locationPattern
     * @return {@code List<Resource>}
     */
    protected List<Resource> readPluginEhcacheFiles(String locationPattern) {
        List<Resource> resourceList = new ArrayList<>();

        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            resourceList = Arrays.asList(resolver.getResources(locationPattern));
        } catch (IOException e) {
            LOG.error("Error while reading [{}] files", locationPattern, e);
        }
        return resourceList;
    }

    /**
     * Applies the plugin caches defined in either *plugin-default-ehcache.xml either *plugin-ehcache.xml file
     *
     * @param cacheManager Domibus core cacheManager
     * @param resource     new Resource file
     */
    protected void applyPluginCacheConfig(EhcacheCachingProvider cachingProvider, @NotNull CacheManager cacheManager, @NotNull Resource resource) {
        final String configurationFileName = resource.getFilename();
        if (configurationFileName == null) {
            LOG.info("unable to add plugin ehcache config from [{}]", resource);
            return;
        }
        LOG.debug("Adding the following plugin ehcache file [{}]", configurationFileName);
        try {
            CacheManager pluginCacheManager = cachingProvider.getCacheManager(
                    resource.getURL().toURI(),
                    getClass().getClassLoader());
            overridesDefaultCache(cacheManager, pluginCacheManager);
            pluginCacheManager.close();
        } catch (OverlappingFileLockException e) {
            throw new DomibusCacheException(DOM_016, "You cannot define an extra persistence service using the same directory attribute value inside [" + configurationFileName + "]", e);
        } catch (IOException | URISyntaxException e) {
            LOG.error("Error while loading cache from [{}]", configurationFileName, e);
        }
    }

    /**
     * Hybrid override: preserves configuration from Ehcache XML and logs them.
     */
    protected void overridesDefaultCache(@NotNull CacheManager targetCacheManager, @NotNull CacheManager sourceCacheManager) {
        List<String> listOfExistingCacheNames = listExistingCacheNames(targetCacheManager);

        for (String cacheName : sourceCacheManager.getCacheNames()) {
            LOG.debug("Overriding cache [{}] in default cache manager", cacheName);

            if (sourceCacheManager.getCache(cacheName) == null) {
                LOG.debug("Cache [{}] not found in source cache manager, skipping", cacheName);
                continue;
            }

            // Destroy existing cache if present
            if (listOfExistingCacheNames.contains(cacheName)) {
                targetCacheManager.destroyCache(cacheName);
                LOG.debug("Destroyed existing cache [{}]", cacheName);
            }

            copyCache(targetCacheManager, sourceCacheManager, cacheName);
        }
    }

    private void copyCache(@NotNull CacheManager targetCacheManager, @NotNull CacheManager sourceCacheManager, String cacheName) {
        // Get the source cache
        javax.cache.Cache<?, ?> sourceCache = sourceCacheManager.getCache(cacheName);
        if (sourceCache == null) {
            LOG.warn("Cache [{}] not found in source cache manager, skipping", cacheName);
            return;
        }

        try {
            // --- Hybrid: unwrap to Ehcache only for config ---
            org.ehcache.Cache<?, ?> ehcache = sourceCache.unwrap(org.ehcache.Cache.class);
            if (ehcache == null) {
                throw new UnsupportedOperationException("Cache [" + cacheName + "] does not support unwrapping to Ehcache");
            }
            org.ehcache.config.CacheConfiguration<?, ?> ehConfig = ehcache.getRuntimeConfiguration();

            // Log full expiry info
            org.ehcache.expiry.ExpiryPolicy<?, ?> expiry = ehConfig.getExpiryPolicy();

            // Do NOT log the Duration of the expiry here if it's a DomibusCacheDynamicExpiryPolicy
            // because the context is not yet fully initialized, and it will throw a NPE.
            if (expiry != null && !(expiry instanceof DomibusCacheDynamicExpiryPolicy)) {
                Duration creationTtl = expiry.getExpiryForCreation(null, null);
                Duration updateTtl = expiry.getExpiryForUpdate(null, null, null);

                LOG.debug("Cache [{}] Expiry Policy: TTL (creation) = {}, TTL (update) = {}", cacheName, creationTtl, updateTtl);
            }

            // Recreate cache in target Ehcache manager
            org.ehcache.CacheManager nativeDefault = targetCacheManager.unwrap(org.ehcache.CacheManager.class);
            nativeDefault.createCache(cacheName, ehConfig);
            LOG.debug("Created cache [{}] in default cache manager using Ehcache config", cacheName);
        } catch (UnsupportedOperationException e) {
            LOG.warn("Cache [{}] does not support Ehcache configuration", cacheName, e);
            // Fallback: pure JCache
            javax.cache.configuration.Configuration<?, ?> jcacheConfig =
                    sourceCache.getConfiguration(javax.cache.configuration.Configuration.class);

            targetCacheManager.createCache(cacheName, jcacheConfig);
            LOG.debug("Created cache [{}] in default cache manager using pure JCache config", cacheName);
            LOG.debug("TTL for cache [{}] may be eternal or default (JCache config does not expose XML TTL)", cacheName);
        }

    }

    protected List<String> listExistingCacheNames(CacheManager cacheManager) {
        return
                StreamSupport.stream(cacheManager.getCacheNames().spliterator(), false)
                        .collect(Collectors.toList());
    }

    private CacheManager getTemporaryCacheManager(EhcacheCachingProvider provider, URI resource, ClassLoader classLoader) {
        try {
            URL url = resource.toURL();
            XmlConfiguration xmlConfiguration = new DomibusXmlConfiguration(url, classLoader);
            return provider.getCacheManager(url.toURI(), xmlConfiguration);
        } catch (Exception e) {
            throw new DomibusCacheException(DOM_016, "There was an issue creating the cache manager for [" + resource + "]", e);
        }
    }

    /**
     * An XML configuration which overrides the default persistence service root directory. This XML configuration should
     * only be used by cache managers which are created temporarily for loading the XML content into their corresponding
     * Java objects.
     *
     * <p>If any persistent service is present, we update its root directory to a temporary location on the disk and
     * thus avoid any possible {@code OverlappingFileLockException} in case this would collide with the default
     * persistence service root directory location. The temporary cache manager created this way doesn't actually
     * use the temporary root directory because its purpose is just to merge its cache object into the real
     * cache manager, before being finally destroyed.</p>
     *
     * @author Sebastian-Ion TINCU
     * @since 5.2.2
     */
    private static final class DomibusXmlConfiguration extends XmlConfiguration {

        public DomibusXmlConfiguration(URL url, final ClassLoader classLoader) {
            super(url, classLoader);
        }

        @Override
        public Collection<ServiceCreationConfiguration<?, ?>> getServiceCreationConfigurations() {
            return super.getServiceCreationConfigurations().stream()
                    .map(serviceConfiguration -> {
                        if (serviceConfiguration instanceof DefaultPersistenceConfiguration) {
                            LOG.info("Overriding the default persistence configuration with a temporary root directory");
                            Path tempDirectory;
                            try {
                                tempDirectory = Files.createTempDirectory("domibus-temp-cache-");
                            } catch (IOException e) {
                                throw new DomibusCacheException(DOM_016, "Could not create a temporary cache directory", e);
                            }
                            return new CacheManagerPersistenceConfiguration(tempDirectory.toFile());
                        }
                        return serviceConfiguration;
                    }).toList();
        }
    }
}
