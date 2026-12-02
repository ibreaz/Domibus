package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitAcquisitionBudget;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import static eu.domibus.api.ratelimit.RateLimitValidation.requireNotNull;
import static eu.domibus.core.ratelimit.DefaultRateLimiterService.checkInterrupted;

/**
 * Applies the domain's matching rules in priority order. Each count rule charges one request
 * and each byte rule charges its complete measured payload size. Earlier debits are retained
 * if a later rule rejects the request or requires a missing measurement.
 */
@Service
public class ConfiguredRateLimiterService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ConfiguredRateLimiterService.class);

    protected final RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider;

    protected final RateLimiterServiceProvider rateLimiterServiceProvider;

    protected final DomainContextProvider domainContextProvider;

    /** Uses domain configuration to select matching rules and their configured storage service. */
    public ConfiguredRateLimiterService(RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider,
                                        RateLimiterServiceProvider rateLimiterServiceProvider,
                                        DomainContextProvider domainContextProvider) {
        this.rateLimiterConfigurationProvider = requireNotNull(rateLimiterConfigurationProvider, "rateLimiterConfigurationProvider");
        this.rateLimiterServiceProvider = requireNotNull(rateLimiterServiceProvider, "rateLimiterServiceProvider");
        this.domainContextProvider = requireNotNull(domainContextProvider, "domainContextProvider");
    }

    /** Evaluates the current domain's rules when the complete payload size is unavailable. */
    public RateLimiterEvaluationResult tryConsume(RateLimitDirection direction, Map<String, String> attributes) {
        final Domain domain = domainContextProvider.getCurrentDomain();
        return tryConsume(domain, direction, attributes);
    }

    /** Evaluates the current domain's rules with a measured payload size, including zero. */
    public RateLimiterEvaluationResult tryConsume(RateLimitDirection direction, Map<String, String> attributes, long payloadSizeBytes) {
        final Domain domain = domainContextProvider.getCurrentDomain();
        return tryConsume(domain, direction, attributes, payloadSizeBytes);
    }

    /**
     * Evaluates matching rules without a complete payload measurement. Count rules can proceed.
     * Reaching a byte rule raises a Domibus input error and preserves earlier debits.
     */
    public RateLimiterEvaluationResult tryConsume(Domain domain, RateLimitDirection direction, Map<String, String> attributes) {
        return evaluateRules(domain, direction, attributes, OptionalLong.empty());
    }

    /**
     * Evaluates matching rules with the complete payload size in bytes. A known zero passes a byte
     * rule without a debit. Each reached count rule still charges one request.
     *
     * @throws DomibusRateLimitException if the supplied size is negative
     */
    public RateLimiterEvaluationResult tryConsume(Domain domain, RateLimitDirection direction, Map<String, String> attributes,
                                                 long payloadSizeBytes) {
        if (payloadSizeBytes < 0) {
            throw new DomibusRateLimitException("payloadSizeBytes must not be negative");
        }
        return evaluateRules(domain, direction, attributes, OptionalLong.of(payloadSizeBytes));
    }

    /**
     * Uses a single acquisition deadline across the ordered rules. Returns the evaluated decisions
     * through the first rejection, or an accepted result with an empty list when no rules match.
     */
    private RateLimiterEvaluationResult evaluateRules(Domain domain, RateLimitDirection direction, Map<String, String> attributes,
                                                      OptionalLong payloadSizeBytes) {
        requireNotNull(domain, "domain");
        requireNotNull(direction, "direction");

        final DomainRateLimiterConfiguration domainConfiguration = rateLimiterConfigurationProvider.getConfiguration(domain);
        final List<ResolvedRateLimitRule> rules = domainConfiguration.resolve(domain, direction, attributes);
        final List<RateLimitDecision> decisions = new ArrayList<>();
        if (rules.isEmpty()) {
            return RateLimiterEvaluationResult.accepted(decisions);
        }
        final RateLimitAcquisitionBudget budget = new RateLimitAcquisitionBudget(domainConfiguration.getAcquireTimeoutMillis());
        for (ResolvedRateLimitRule rule : rules) {
            final RateLimitDecision decision = evaluateRule(domain, rule, payloadSizeBytes, domainConfiguration, budget);
            decisions.add(decision);
            if (!decision.isAccepted()) {
                return RateLimiterEvaluationResult.rejected(decisions, decision);
            }
        }
        return RateLimiterEvaluationResult.accepted(decisions);
    }

    /**
     * Selects the charge in this rule's units before accessing quota. Under ALLOW a classified
     * storage failure, whether it happens while the domain's storage is opened or while quota is
     * acquired, bypasses only this rule, so later rules can still reject the request.
     */
    private RateLimitDecision evaluateRule(Domain domain, ResolvedRateLimitRule rule, OptionalLong payloadSizeBytes,
                                           DomainRateLimiterConfiguration domainConfiguration, RateLimitAcquisitionBudget budget) {
        // A byte rule can finish without entering the leasing service's cancellation checks.
        checkInterrupted();
        final RateLimitConfiguration configuration = rule.getConfiguration();
        final RateLimitKey key = rule.getKey();
        final long cost = switch (configuration.getCostType()) {
            case REQUEST_COUNT -> 1L;
            case PAYLOAD_SIZE -> payloadSizeBytes.orElseThrow(() ->
                    new DomibusRateLimitException("Payload size is unavailable for rate limiter rule [" + configuration.getRuleId() + "]"));
        };
        if (cost == 0) {
            final String storageKey = key.toStorageKey(configuration);
            return RateLimitDecision.accepted(storageKey, configuration.getRuleId(), 0L, 0L);
        }

        try {
            final RateLimiterService rateLimiterService = rateLimiterServiceProvider.getRateLimiterService(domain, domainConfiguration);
            return rateLimiterService.tryConsume(key, configuration, cost, budget);
        } catch (DomibusRateLimitStorageException failure) {
            if (domainConfiguration.getStorageFailureAction() != RateLimiterStorageFailureAction.ALLOW) {
                throw failure;
            }
            LOG.warn("Rate limiter bypassed quota verification for domain [{}], direction [{}], rule [{}], storage failure action [ALLOW]",
                    key.getTenant(), key.getDirection(), configuration.getRuleId(), failure);
            final String storageKey = key.toStorageKey(configuration);
            return RateLimitDecision.allowedUnverified(storageKey, configuration.getRuleId());
        }
    }
}
