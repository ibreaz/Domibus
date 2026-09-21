package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Factory for domain-scoped rate limiter configuration providers.
 */
@Service
public class DomainRateLimiterConfigurationProviderFactory {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomainRateLimiterConfigurationProviderFactory.class);

    protected final DomibusPropertyProvider domibusPropertyProvider;

    public DomainRateLimiterConfigurationProviderFactory(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    public DomainRateLimiterConfigurationProvider domainRateLimiterConfigurationProvider(Domain domain) {
        LOG.debug("Instantiating the rate limiter configuration provider for domain [{}]", domain);

        final DomainRateLimiterConfigurationProvider provider = new DomainRateLimiterConfigurationProvider(domain, domibusPropertyProvider);
        provider.init();
        return provider;
    }
}
