package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDecision;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimiterService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfiguredRateLimiterServiceTest {

    protected static final Domain DOMAIN = new Domain("blue", "Blue");

    @ParameterizedTest
    @EnumSource(RateLimiterStorageFailureAction.class)
    void returnsFirstRejectedDecisionAndStopsEvaluation(RateLimiterStorageFailureAction action) {
        DomainRateLimiterConfiguration domainConfiguration = new DomainRateLimiterConfiguration(
                true,
                RateLimiterStorageType.HAZELCAST,
                action,
                List.of(globalRule(), specificRule()));
        AtomicInteger invocationCount = new AtomicInteger();
        RateLimiterService rateLimiterService = new RateLimiterService() {
            @Override
            public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration) {
                return tryConsume(key, configuration, 1L);
            }

            @Override
            public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost) {
                invocationCount.incrementAndGet();
                assertEquals(1L, requestCost);
                assertEquals(DOMAIN.getCode(), key.getTenant());
                assertEquals(RateLimitDirection.RECEIVING, key.getDirection());

                if ("specific".equals(configuration.getRuleId())) {
                    return RateLimitDecision.quotaExhausted("specificKey", "specific", 1_000L);
                }
                return RateLimitDecision.accepted("globalKey", "global", 1L, 0L);
            }
        };
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(
                configurationProvider(domainConfiguration),
                rateLimiterServiceProvider(RateLimiterStorageType.HAZELCAST, rateLimiterService),
                domainContextProvider());

        RateLimiterEvaluationResult result = service.tryConsume(RateLimitDirection.RECEIVING, Map.of("partyFrom", "domibus-blue"));

        assertFalse(result.isAccepted());
        assertEquals("specific", result.getRejectedDecision().getRuleId());
        assertEquals(1, result.getDecisions().size());
        assertEquals(1, invocationCount.get());
    }

    @Test
    void acceptsWhenDisabled() {
        AtomicInteger invocationCount = new AtomicInteger();
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(
                configurationProvider(new DomainRateLimiterConfiguration(false, RateLimiterStorageType.LOCAL, RateLimiterStorageFailureAction.REJECT, List.of())),
                new RateLimiterServiceProvider(Map.of()),
                domainContextProvider());

        RateLimiterEvaluationResult result = service.tryConsume(RateLimitDirection.RECEIVING, Map.of());

        assertTrue(result.isAccepted());
        assertTrue(result.getDecisions().isEmpty());
        assertEquals(0, invocationCount.get());
    }

    @Test
    void usesConfiguredStorageType() {
        DomainRateLimiterConfiguration domainConfiguration = new DomainRateLimiterConfiguration(
                true,
                RateLimiterStorageType.LOCAL,
                RateLimiterStorageFailureAction.REJECT,
                List.of(globalRule()));
        AtomicInteger localInvocationCount = new AtomicInteger();
        AtomicInteger hazelcastInvocationCount = new AtomicInteger();
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(
                configurationProvider(domainConfiguration),
                new RateLimiterServiceProvider(Map.of(
                        RateLimiterStorageType.LOCAL, acceptingRateLimiterService("localKey", localInvocationCount),
                        RateLimiterStorageType.HAZELCAST, acceptingRateLimiterService("hazelcastKey", hazelcastInvocationCount))),
                domainContextProvider());

        RateLimiterEvaluationResult result = service.tryConsume(RateLimitDirection.RECEIVING, Map.of());

        assertTrue(result.isAccepted());
        assertEquals(1, localInvocationCount.get());
        assertEquals(0, hazelcastInvocationCount.get());
        assertEquals("localKey", result.getDecisions().get(0).getStorageKey());
    }

    @Test
    void acceptsWhenStorageServiceIsMissingAndStorageFailureActionIsAllow() {
        DomainRateLimiterConfiguration domainConfiguration = new DomainRateLimiterConfiguration(
                true,
                RateLimiterStorageType.LOCAL,
                RateLimiterStorageFailureAction.ALLOW,
                List.of(globalRule()));
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(
                configurationProvider(domainConfiguration),
                new RateLimiterServiceProvider(Map.of()),
                domainContextProvider());

        RateLimiterEvaluationResult result = service.tryConsume(RateLimitDirection.RECEIVING, Map.of());

        assertTrue(result.isAccepted());
        assertTrue(result.getDecisions().isEmpty());
    }

    @Test
    void propagatesMissingStorageServiceWhenStorageFailureActionIsReject() {
        DomainRateLimiterConfiguration domainConfiguration = new DomainRateLimiterConfiguration(
                true, RateLimiterStorageType.LOCAL, RateLimiterStorageFailureAction.REJECT, List.of(globalRule()));
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(
                configurationProvider(domainConfiguration), new RateLimiterServiceProvider(Map.of()), domainContextProvider());

        assertThrows(DomibusRateLimitException.class,
                () -> service.tryConsume(RateLimitDirection.RECEIVING, Map.of()));
    }

    @ParameterizedTest
    @EnumSource(RateLimiterStorageFailureAction.class)
    void appliesStorageFailureActionWhenAcquisitionThrows(RateLimiterStorageFailureAction action) {
        DomainRateLimiterConfiguration domainConfiguration = new DomainRateLimiterConfiguration(
                true, RateLimiterStorageType.LOCAL, action, List.of(globalRule()));
        DomibusRateLimitException failure = new DomibusRateLimitException("Storage unavailable");
        RateLimiterService rateLimiterService = new RateLimiterService() {
            @Override
            public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration) {
                throw failure;
            }

            @Override
            public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost) {
                throw failure;
            }
        };
        ConfiguredRateLimiterService service = new ConfiguredRateLimiterService(
                configurationProvider(domainConfiguration),
                rateLimiterServiceProvider(RateLimiterStorageType.LOCAL, rateLimiterService),
                domainContextProvider());

        if (action == RateLimiterStorageFailureAction.ALLOW) {
            RateLimiterEvaluationResult result = service.tryConsume(RateLimitDirection.RECEIVING, Map.of());
            assertTrue(result.isAccepted());
            assertTrue(result.getDecisions().isEmpty());
        } else {
            assertSame(failure, assertThrows(DomibusRateLimitException.class,
                    () -> service.tryConsume(RateLimitDirection.RECEIVING, Map.of())));
        }
    }

    protected RateLimiterConfigurationProviderImpl configurationProvider(DomainRateLimiterConfiguration domainConfiguration) {
        return new RateLimiterConfigurationProviderImpl(null, null) {
            @Override
            public DomainRateLimiterConfiguration getConfiguration(Domain domain) {
                assertEquals(DOMAIN, domain);
                return domainConfiguration;
            }
        };
    }

    protected DomainContextProvider domainContextProvider() {
        return new DomainContextProvider() {
            @Override
            public Domain getCurrentDomain() {
                return DOMAIN;
            }

            @Override
            public Domain getCurrentDomainSafely() {
                return DOMAIN;
            }

            @Override
            public void setCurrentDomain(String domainCode) {
            }

            @Override
            public void setCurrentDomainWithValidation(String domainCode) {
            }

            @Override
            public void setCurrentDomain(Domain domain) {
            }

            @Override
            public void clearCurrentDomain() {
            }
        };
    }

    protected RateLimiterServiceProvider rateLimiterServiceProvider(RateLimiterStorageType storageType, RateLimiterService rateLimiterService) {
        return new RateLimiterServiceProvider(Map.of(storageType, rateLimiterService));
    }

    protected RateLimiterService acceptingRateLimiterService(String storageKey, AtomicInteger invocationCount) {
        return new RateLimiterService() {
            @Override
            public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration) {
                return tryConsume(key, configuration, 1L);
            }

            @Override
            public RateLimitDecision tryConsume(RateLimitKey key, RateLimitConfiguration configuration, long requestCost) {
                invocationCount.incrementAndGet();
                return RateLimitDecision.accepted(storageKey, configuration.getRuleId(), requestCost, 0L);
            }
        };
    }

    protected RateLimiterRule globalRule() {
        return new RateLimiterRule("receivingGlobal", "Global", true, 100, RateLimitDirection.RECEIVING, Map.of(), configuration("receivingGlobal", 1_000L));
    }

    protected RateLimiterRule specificRule() {
        return new RateLimiterRule("specific", "Specific", true, 100, RateLimitDirection.RECEIVING, Map.of("partyFrom", "domibus-blue"), configuration("specific", 25L));
    }

    protected RateLimitConfiguration configuration(String ruleId, long limit) {
        return RateLimitConfiguration.builder()
                .maxBuckets(10_000)
                .ruleId(ruleId)
                .limit(limit)
                .windowMillis(300_000L)
                .bucketMillis(5_000L)
                .maxLeaseUnits(20L)
                .maxLeasePercentage(10)
                .leaseTtlMillis(5_000L)
                .costType(RateLimitCostType.REQUEST_COUNT)
                .build();
    }
}
