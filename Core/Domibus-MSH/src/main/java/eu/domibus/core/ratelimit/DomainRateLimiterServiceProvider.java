package eu.domibus.core.ratelimit;

import com.hazelcast.core.HazelcastInstance;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.ratelimit.hazelcast.HazelcastRateLimiterStorage;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfigurationProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Creates the rate limiter of each domain and storage type on first use and keeps it for the life of the
 * application. A configuration reload therefore keeps the quota already used: the local storage is that quota,
 * and the limiter's local leases stay valid until they expire.
 * <p>
 * Local storage counts a domain's quota in this node's memory. Hazelcast storage shares it across the cluster
 * through the domain's map, so it needs the Hazelcast instance that only a cluster deployment creates. The map
 * settings are read when the domain's storage is created; changing them later applies after a restart, because
 * the settings of a live map must not change.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@Service
public class DomainRateLimiterServiceProvider implements RateLimiterServiceProvider {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomainRateLimiterServiceProvider.class);

    private static final Clock CLOCK = Clock.systemUTC();

    protected final RateLimiterHazelcastMapConfigurationProvider hazelcastMapConfigurationProvider;

    protected final ObjectProvider<HazelcastInstance> hazelcastInstanceProvider;

    private final ConcurrentMap<DomainStorage, RateLimiterService> services = new ConcurrentHashMap<>();

    /**
     * @param hazelcastInstanceProvider the cluster's Hazelcast instance; empty outside a cluster deployment
     */
    public DomainRateLimiterServiceProvider(RateLimiterHazelcastMapConfigurationProvider hazelcastMapConfigurationProvider,
                                            ObjectProvider<HazelcastInstance> hazelcastInstanceProvider) {
        this.hazelcastMapConfigurationProvider = requireNotNull(hazelcastMapConfigurationProvider, "hazelcastMapConfigurationProvider");
        this.hazelcastInstanceProvider = requireNotNull(hazelcastInstanceProvider, "hazelcastInstanceProvider");
    }

    /**
     * The limiter's own acquire timeout is the domain's value when the limiter is created. It only applies to
     * callers that pass no acquisition budget; {@link ConfiguredRateLimiterService} always passes the current one.
     */
    @Override
    public RateLimiterService getRateLimiterService(Domain domain, DomainRateLimiterConfiguration configuration) {
        requireNotNull(domain, "domain");
        requireNotNull(configuration, "configuration");
        final DomainStorage domainStorage = new DomainStorage(domain, configuration.getStorageType());
        return services.computeIfAbsent(domainStorage, created -> createService(created, configuration.getAcquireTimeoutMillis()));
    }

    protected RateLimiterService createService(DomainStorage domainStorage, long acquireTimeoutMillis) {
        LOG.info("Creating the rate limiter with [{}] storage for domain [{}]", domainStorage.storageType().getKey(), domainStorage.domain());
        return new DefaultRateLimiterService(createStorage(domainStorage), CLOCK, acquireTimeoutMillis);
    }

    protected RateLimiterStorage createStorage(DomainStorage domainStorage) {
        return switch (domainStorage.storageType()) {
            case LOCAL -> new InMemoryRateLimiterStorage();
            case HAZELCAST -> createHazelcastStorage(domainStorage.domain());
        };
    }

    protected RateLimiterStorage createHazelcastStorage(Domain domain) {
        final HazelcastInstance hazelcastInstance = hazelcastInstanceProvider.getIfAvailable();
        if (hazelcastInstance == null) {
            throw new DomibusRateLimitException("Rate limiter storage [" + RateLimiterStorageType.HAZELCAST.getKey()
                    + "] of domain [" + domain + "] needs a cluster deployment; use ["
                    + RateLimiterStorageType.LOCAL.getKey() + "] storage outside a cluster");
        }
        return new HazelcastRateLimiterStorage(hazelcastInstance, hazelcastMapConfigurationProvider.getConfiguration(domain));
    }

    /** Identifies the limiter of one domain in one storage. */
    protected record DomainStorage(Domain domain, RateLimiterStorageType storageType) {
    }
}
