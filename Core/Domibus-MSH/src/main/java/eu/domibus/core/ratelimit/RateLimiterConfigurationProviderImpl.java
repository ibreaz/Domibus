package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Caches rate limiter configuration per Domibus domain.
 */
@Service
public class RateLimiterConfigurationProviderImpl {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(RateLimiterConfigurationProviderImpl.class);

    protected final DomainRateLimiterConfigurationProviderFactory domainRateLimiterConfigurationProviderFactory;
    protected final DomainContextProvider domainContextProvider;
    protected final ConcurrentMap<Domain, DomainRateLimiterConfigurationProvider> domainProviders = new ConcurrentHashMap<>();

    public RateLimiterConfigurationProviderImpl(DomainRateLimiterConfigurationProviderFactory domainRateLimiterConfigurationProviderFactory,
                                                DomainContextProvider domainContextProvider) {
        this.domainRateLimiterConfigurationProviderFactory = domainRateLimiterConfigurationProviderFactory;
        this.domainContextProvider = domainContextProvider;
    }

    public DomainRateLimiterConfiguration getCurrentDomainConfiguration() {
        return getConfiguration(domainContextProvider.getCurrentDomain());
    }

    public DomainRateLimiterConfiguration getConfiguration(Domain domain) {
        requireNotNull(domain, "domain");
        return getDomainProvider(domain).getConfiguration();
    }

    public void reset(Domain domain) {
        requireNotNull(domain, "domain");
        LOG.info("Resetting rate limiter configuration for domain [{}]", domain);
        domainProviders.remove(domain);
    }

    public void resetAll() {
        LOG.info("Resetting rate limiter configuration for all domains");
        domainProviders.clear();
    }

    protected DomainRateLimiterConfigurationProvider getDomainProvider(Domain domain) {
        return domainProviders.computeIfAbsent(domain, domainRateLimiterConfigurationProviderFactory::domainRateLimiterConfigurationProvider);
    }

    Map<Domain, DomainRateLimiterConfigurationProvider> getDomainProviders() {
        return domainProviders;
    }
}
