package eu.domibus.core.cache;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MpcEntity;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.ExecutorWaitPolicy;
import eu.domibus.core.message.dictionary.MpcDao;
import eu.domibus.core.message.dictionary.MpcDictionaryService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static eu.domibus.test.common.DomibusMTDomains.*;
import static org.junit.jupiter.api.Assertions.*;

class HibernateTenantCacheIT extends AbstractTomcatTestIT {

    @Autowired
    private MpcDictionaryService mpcDictionaryService;

    @Autowired
    private MpcDao mpcDao;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void dictionaryQueriesAndSecondLevelCacheRemainIsolatedBetweenDomains() {
        String mpcValue = "urn:domibus:it:cache:" + UUID.randomUUID();
        Domain defaultDomain = getDomain(DOMAIN_DEFAULT);
        Domain redDomain = getDomain(DOMAIN_RED);
        Map<Domain, Long> createdIds = new LinkedHashMap<>();
        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        Statistics statistics = sessionFactory.getStatistics();
        boolean statisticsEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            for (Domain domain : ALL_DOMAINS) {
                Long id = inDomain(domain, () -> mpcDictionaryService.findOrCreateMpc(mpcValue).getEntityId());
                createdIds.put(domain, id);
            }
            long defaultId = createdIds.get(defaultDomain);
            long redId = createdIds.get(redDomain);
            assertNotEquals(defaultId, redId);

            for (Domain domain : ALL_DOMAINS) {
                inDomain(domain, () -> {
                    sessionFactory.getCache().evictEntityData(MpcEntity.class, createdIds.get(domain));
                    return null;
                });
                assertEquals(mpcValue, inDomain(domain, () -> mpcDao.read(createdIds.get(domain)).getValue()));
                long hits = statistics.getDomainDataRegionStatistics(MpcEntity.class.getName()).getHitCount();
                assertEquals(mpcValue, inDomain(domain, () -> mpcDao.read(createdIds.get(domain)).getValue()));
                assertTrue(statistics.getDomainDataRegionStatistics(MpcEntity.class.getName()).getHitCount() > hits,
                        "A new transaction must load the dictionary entry from Hibernate L2 cache");
            }

            assertNull(inDomain(redDomain, () -> mpcDao.read(defaultId)));
            assertNull(inDomain(defaultDomain, () -> mpcDao.read(redId)));
            for (Domain domain : ALL_DOMAINS) {
                assertEquals(createdIds.get(domain), inDomain(domain,
                        () -> mpcDictionaryService.findOrCreateMpc(mpcValue).getEntityId()));
                long queryHits = statistics.getQueryCacheHitCount();
                assertEquals(createdIds.get(domain), inDomain(domain,
                        () -> mpcDictionaryService.findOrCreateMpc(mpcValue).getEntityId()));
                assertTrue(statistics.getQueryCacheHitCount() > queryHits);
            }
        } finally {
            try {
                createdIds.forEach((domain, id) -> inDomain(domain, () -> {
                    MpcEntity entity = mpcDao.read(id);
                    if (entity != null) {
                        mpcDao.delete(entity);
                    }
                    return null;
                }));
            } finally {
                statistics.setStatisticsEnabled(statisticsEnabled);
            }
        }
    }

    private <T> T inDomain(Domain domain, Supplier<T> operation) {
        return domainTaskExecutor.submitCallable(
                () -> new TransactionTemplate(transactionManager).execute(status -> operation.get()),
                domain, SecurityContextHolder.getContext().getAuthentication(), ExecutorWaitPolicy.WAIT, 60L, TimeUnit.SECONDS, null);
    }
}
