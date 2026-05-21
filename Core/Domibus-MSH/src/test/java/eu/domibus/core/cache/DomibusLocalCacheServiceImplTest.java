package eu.domibus.core.cache;

import com.google.common.collect.Lists;
import eu.domibus.api.cluster.SignalService;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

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
        domibusCacheService = new DomibusLocalCacheServiceImpl(cacheManager, new ArrayList<>(), localContainerEntityManagerFactoryBean);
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
    @Disabled("EDELIVERY-16641")
    public void clearAllCaches() {
        Collection<String> cacheNames = new ArrayList<>();
        String cacheName = "cache1";
        cacheNames.add(cacheName);
        when(cacheManager.getCacheNames()).thenReturn(cacheNames);

        domibusCacheService.clearAllCaches(true);

        verify(domibusCacheService).notifyClearAllCaches();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void clear2LCaches(@Mock SessionFactory sessionFactory) {

        domibusCacheService.clear2LCCaches(true);

        verify(domibusCacheService).notifyClear2LCaches();
    }
}
