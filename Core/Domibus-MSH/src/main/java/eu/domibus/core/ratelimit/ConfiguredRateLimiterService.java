package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;

/**
 * Applies the rate limiter rules configured for the current Domibus domain.
 */
public class ConfiguredRateLimiterService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ConfiguredRateLimiterService.class);

    protected final RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider;
    protected final RateLimiterServiceProvider rateLimiterServiceProvider;
    protected final DomainContextProvider domainContextProvider;

    public ConfiguredRateLimiterService(RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider,
                                        RateLimiterServiceProvider rateLimiterServiceProvider,
                                        DomainContextProvider domainContextProvider) {
        this.rateLimiterConfigurationProvider = requireNotNull(rateLimiterConfigurationProvider, "rateLimiterConfigurationProvider");
        this.rateLimiterServiceProvider = requireNotNull(rateLimiterServiceProvider, "rateLimiterServiceProvider");
        this.domainContextProvider = requireNotNull(domainContextProvider, "domainContextProvider");
    }

    public RateLimiterEvaluationResult tryConsume(RateLimitDirection direction, Map<String, String> attributes) {
        return tryConsume(direction, attributes, 1L);
    }

    public RateLimiterEvaluationResult tryConsume(RateLimitDirection direction, Map<String, String> attributes, long requestCost) {
        return tryConsume(domainContextProvider.getCurrentDomain(), direction, attributes, requestCost);
    }

    public RateLimiterEvaluationResult tryConsume(Domain domain, RateLimitDirection direction, Map<String, String> attributes, long requestCost) {
        requireNotNull(domain, "domain");
        requireNotNull(direction, "direction");

        final DomainRateLimiterConfiguration domainConfiguration = rateLimiterConfigurationProvider.getConfiguration(domain);
        final List<ResolvedRateLimitRule> rules = domainConfiguration.resolve(domain, direction, attributes);
        final List<RateLimitDecision> decisions = new ArrayList<>();
        if (rules.isEmpty()) {
            return RateLimiterEvaluationResult.accepted(decisions);
        }
        final RateLimiterService rateLimiterService;
        try {
            rateLimiterService = rateLimiterServiceProvider.getRateLimiterService(domainConfiguration.getStorageType());
        } catch (RuntimeException e) {
            if (domainConfiguration.getStorageFailureAction() == RateLimiterStorageFailureAction.ALLOW) {
                LOG.warn("Rate limiter allowed request after failure for domain [{}], direction [{}], storage type [{}], storage failure action [ALLOW]", domain, direction, domainConfiguration.getStorageType(), e);
                return RateLimiterEvaluationResult.accepted(decisions);
            }
            throw e;
        }

        for (ResolvedRateLimitRule rule : rules) {
            final RateLimitDecision decision;
            try {
                decision = rateLimiterService.tryConsume(rule.getKey(), rule.getConfiguration(), requestCost);
            } catch (RuntimeException e) {
                if (domainConfiguration.getStorageFailureAction() == RateLimiterStorageFailureAction.ALLOW) {
                    LOG.warn("Rate limiter allowed request after failure for domain [{}], direction [{}], rule [{}], storage failure action [ALLOW]", domain, direction, rule.getConfiguration().getRuleId(), e);
                    return RateLimiterEvaluationResult.accepted(decisions);
                }
                throw e;
            }

            decisions.add(decision);
            if (!decision.isAccepted()) {
                return RateLimiterEvaluationResult.rejected(decisions, decision);
            }
        }

        return RateLimiterEvaluationResult.accepted(decisions);
    }
}
