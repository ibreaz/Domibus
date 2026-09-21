package eu.domibus.core.property.listeners;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyChangeListener;
import eu.domibus.core.ratelimit.RateLimiterConfigurationProviderImpl;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER;

/**
 * Handles changes to rate limiter configuration properties.
 */
@Service
public class RateLimiterConfigurationChangeListener implements DomibusPropertyChangeListener {

    protected final DomainService domainService;
    protected final RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider;

    public RateLimiterConfigurationChangeListener(DomainService domainService,
                                                  RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider) {
        this.domainService = domainService;
        this.rateLimiterConfigurationProvider = rateLimiterConfigurationProvider;
    }

    @Override
    public boolean handlesProperty(String propertyName) {
        return StringUtils.startsWithIgnoreCase(propertyName, DOMIBUS_RATE_LIMITER);
    }

    @Override
    public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
        final Domain domain = domainService.getDomain(domainCode);
        rateLimiterConfigurationProvider.reset(domain);
    }
}
