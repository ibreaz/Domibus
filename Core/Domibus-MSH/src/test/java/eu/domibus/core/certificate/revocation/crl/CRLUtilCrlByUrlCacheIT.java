package eu.domibus.core.certificate.revocation.crl;

import eu.domibus.api.util.HttpUtil;
import eu.domibus.core.cache.DomibusCacheConfiguration;
import eu.domibus.core.util.DateUtilImpl;
import eu.domibus.test.common.PKIUtil;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.ehcache.config.Configuration;
import org.ehcache.config.FluentCacheConfigurationBuilder;
import org.ehcache.jsr107.EhcacheCachingProvider;
import org.ehcache.spi.serialization.Serializer;
import org.ehcache.spi.serialization.SerializerException;
import org.ehcache.xml.XmlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.cache.jcache.JCacheCacheManager;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.math.BigInteger;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Security;
import java.security.cert.X509CRL;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static eu.domibus.api.cache.DomibusLocalCacheService.CRL_BY_URL;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_CACHE_LOCATION;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Checks that CRLs are stored in and read back from the crlByUrl cache defined in the default ehcache configuration,
 * whose off-heap and disk tiers serialize the cached values.
 *
 * @author maierga
 * @since 6.0.0
 */
class CRLUtilCrlByUrlCacheIT {

    private static final BigInteger REVOKED_SERIAL = new BigInteger("0400000000011E44A5E404", 16);

    @TempDir
    Path tempDir;

    private final PKIUtil pkiUtil = new PKIUtil();

    private String previousCacheLocation;

    private EhcacheCachingProvider cachingProvider;

    @BeforeEach
    void setUp() {
        Security.addProvider(new BouncyCastleProvider());
        previousCacheLocation = System.setProperty(DOMIBUS_CACHE_LOCATION, tempDir.resolve("cache").toString());
        cachingProvider = new EhcacheCachingProvider();
    }

    @AfterEach
    void tearDown() {
        try {
            cachingProvider.close();
        } finally {
            restoreCacheLocation();
        }
    }

    @Test
    void downloadCRL_readsTheCrlFromTheCrlByUrlCache_whenTheSameUrlIsCheckedTwice() throws Exception {
        // given
        CRLUtil crlUtil = createCrlUtil(createDefaultCacheManager());
        X509CRL crl = pkiUtil.createCRL(List.of(REVOKED_SERIAL));
        String crlUrl = writeCrlFile(crl);

        // when
        crlUtil.downloadCRL(crlUrl, true, 0);
        X509CRL cached = crlUtil.downloadCRL(crlUrl, true, 0);

        // then
        verify(crlUtil, times(1)).downloadCRLFromWebOrClasspath(crlUrl);
        assertArrayEquals(crl.getEncoded(), cached.getEncoded());
        assertTrue(cached.isRevoked(pkiUtil.createCertificate(REVOKED_SERIAL, List.of())));
    }

    @Test
    void downloadCRL_downloadsTheCrlAgain_whenTheCachedCrlCannotBeDeserialized() throws Exception {
        // given
        UnreadableValueSerializer unreadableSerializer = new UnreadableValueSerializer();
        CRLUtil crlUtil = createCrlUtil(createDefaultCacheManagerWithCrlByUrlValueSerializer(unreadableSerializer));
        X509CRL crl = pkiUtil.createCRL(List.of(REVOKED_SERIAL));
        String crlUrl = writeCrlFile(crl);

        // when
        crlUtil.downloadCRL(crlUrl, true, 0);
        X509CRL downloadedAgain = crlUtil.downloadCRL(crlUrl, true, 0);

        // then
        assertTrue(unreadableSerializer.getFailedReadCount() > 0, "The cached CRL should have failed to be deserialized");
        verify(crlUtil, times(2)).downloadCRLFromWebOrClasspath(crlUrl);
        assertArrayEquals(crl.getEncoded(), downloadedAgain.getEncoded());
        assertTrue(downloadedAgain.isRevoked(pkiUtil.createCertificate(REVOKED_SERIAL, List.of())));
    }

    private CRLUtil createCrlUtil(JCacheCacheManager cacheManager) {
        return spy(new CRLUtil(mock(HttpUtil.class), new DateUtilImpl(), cacheManager));
    }

    private JCacheCacheManager createDefaultCacheManager() throws Exception {
        return toSpringCacheManagerWithOwnUri(loadDefaultConfiguration());
    }

    private JCacheCacheManager createDefaultCacheManagerWithCrlByUrlValueSerializer(Serializer<Object> valueSerializer) throws Exception {
        Configuration configuration = loadDefaultConfiguration()
                .derive()
                .updateCache(CRL_BY_URL, cacheBuilder -> withValueSerializer(cacheBuilder, valueSerializer))
                .build();
        return toSpringCacheManagerWithOwnUri(configuration);
    }

    private XmlConfiguration loadDefaultConfiguration() throws IOException {
        URL defaultConfiguration = new ClassPathResource(DomibusCacheConfiguration.CONFIG_EHCACHE_EHCACHE_DEFAULT_XML).getURL();
        return new XmlConfiguration(defaultConfiguration, getClass().getClassLoader());
    }

    private JCacheCacheManager toSpringCacheManagerWithOwnUri(Configuration configuration) {
        return toSpringCacheManager(cachingProvider.getCacheManager(tempDir.toUri(), configuration));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private FluentCacheConfigurationBuilder<?, ?, ?> withValueSerializer(FluentCacheConfigurationBuilder cacheBuilder, Serializer<Object> valueSerializer) {
        return (FluentCacheConfigurationBuilder<?, ?, ?>) cacheBuilder.withValueSerializer(valueSerializer);
    }

    private JCacheCacheManager toSpringCacheManager(javax.cache.CacheManager jCacheManager) {
        JCacheCacheManager cacheManager = new JCacheCacheManager(jCacheManager);
        cacheManager.afterPropertiesSet();
        return cacheManager;
    }

    private String writeCrlFile(X509CRL crl) throws Exception {
        Path crlFile = tempDir.resolve("test.crl");
        Files.write(crlFile, crl.getEncoded());
        return crlFile.toUri().toURL().toString();
    }

    private void restoreCacheLocation() {
        if (previousCacheLocation == null) {
            System.clearProperty(DOMIBUS_CACHE_LOCATION);
        } else {
            System.setProperty(DOMIBUS_CACHE_LOCATION, previousCacheLocation);
        }
    }

    /**
     * Writes the values with Java serialization, but fails every time it reads them back.
     * Counts the failed reads.
     */
    static class UnreadableValueSerializer implements Serializer<Object> {

        private final AtomicInteger failedReadCount = new AtomicInteger();

        int getFailedReadCount() {
            return failedReadCount.get();
        }

        @Override
        public ByteBuffer serialize(Object object) throws SerializerException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(object);
            } catch (IOException e) {
                throw new SerializerException(e);
            }
            return ByteBuffer.wrap(bytes.toByteArray());
        }

        @Override
        public Object read(ByteBuffer binary) throws SerializerException {
            failedReadCount.incrementAndGet();
            throw new SerializerException("The cached value cannot be read");
        }

        @Override
        public boolean equals(Object object, ByteBuffer binary) throws SerializerException {
            return object.equals(read(binary));
        }
    }
}
