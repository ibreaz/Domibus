package eu.domibus.core.cache;

import com.google.common.collect.Lists;
import eu.domibus.api.cluster.SignalService;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.Collection;

import static org.mockito.Mockito.*;

/**
 * @author Sebastian-Ion TINCU
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusLocalCacheServiceImplTest {

    private DomibusLocalCacheServiceImpl domibusCacheService;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private LocalContainerEntityManagerFactoryBean localContainerEntityManagerFactoryBean;

    @Mock
    private Cache cache;

    @Mock
    SignalService signalService;

    @BeforeEach
    void setUp() {
        domibusCacheService = spy(new DomibusLocalCacheServiceImpl(cacheManager, new ArrayList<>(), localContainerEntityManagerFactoryBean));
    }

    @Test
    public void doesNotRefreshTheCacheWhenTheCacheManagerContainsNoCaches() {

        when(cacheManager.getCacheNames()).thenReturn(Lists.<String>newArrayList());

        domibusCacheService.clearCache("cache");
        verify(cache, never()).clear();
    }

    @Test
    public void doesNotRefreshTheCacheWhenTheCacheManagerContainsOnlyNonMatchingCaches() {

        when(cacheManager.getCacheNames()).thenReturn(Lists.newArrayList("nonMatching"));

        domibusCacheService.clearCache("cache");
        verify(cache, never()).clear();
    }

    @Test
    public void doesNotRefreshTheCacheWhenTheCacheManagerContainsNullMatchingCache() {

        when(cacheManager.getCacheNames()).thenReturn(Lists.newArrayList("cache"));

        when(cacheManager.getCache("cache")).thenReturn(null);

        domibusCacheService.clearCache("cache");
        verify(cache, never()).clear();
    }

    @Test
    public void refreshTheCacheWhenTheCacheManagerContainsMatchingCache() {

        when(cacheManager.getCacheNames()).thenReturn(Lists.newArrayList("cache"));

        when(cacheManager.getCache("cache")).thenReturn(cache);

        domibusCacheService.clearCache("cache");
        verify(cache).clear();
    }

    @Test
    public void clearAllCaches() {
        Collection<String> cacheNames = new ArrayList<>();
        String cacheName = "cache1";
        cacheNames.add(cacheName);
        when(cacheManager.getCacheNames()).thenReturn(cacheNames);
        when(cacheManager.getCache(cacheName)).thenReturn(cache);

        domibusCacheService.clearAllCaches(true);

        verify(domibusCacheService).notifyClearAllCaches();
    }

    @Test
    public void clear2LCaches(@Mock SessionFactory sessionFactory,
            @Mock EntityManagerFactory nativeEntityManagerFactory,
            @Mock org.hibernate.Cache secondLevelCache) {
        when(localContainerEntityManagerFactoryBean.getNativeEntityManagerFactory()).thenReturn(nativeEntityManagerFactory);
        when(nativeEntityManagerFactory.unwrap(SessionFactory.class)).thenReturn(sessionFactory);
        when(sessionFactory.getCache()).thenReturn(secondLevelCache);

        domibusCacheService.clear2LCCaches(true);

        verify(domibusCacheService).notifyClear2LCaches();
    }
}
