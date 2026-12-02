package eu.domibus.core.ratelimit;

import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.core.HazelcastInstanceNotActiveException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.DomibusRateLimitStorageException;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.core.ratelimit.hazelcast.RateLimiterHazelcastMapConfigurationProvider;
import eu.domibus.test.common.DomibusMTDomains;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the rate limiter that the Spring context provides, the one Domibus itself calls, and how its provider
 * keeps a domain's quota in the configured storage. The IT context runs as a cluster deployment, so it has a
 * Hazelcast instance. Each test limits submissions to a party of its own and disables the built-in submission rule,
 * so the context's long-lived quota never carries over between tests.
 *
 * @author Ionut Breaz
 */
class DomainRateLimiterServiceProviderIT extends AbstractRateLimiterIT {

    private static final Domain RED = DomibusMTDomains.getDomain(DomibusMTDomains.DOMAIN_RED);

    private static final String SUBMISSION_GLOBAL_RULE = DOMIBUS_RATE_LIMITER_RULE + ".submissionGlobal";

    private static final String PARTY_RULE_NAME = "providerParty";

    private static final String PARTY_RULE = DOMIBUS_RATE_LIMITER_RULE + "." + PARTY_RULE_NAME;

    private static final long PARTY_LIMIT = 2;

    private static HazelcastInstance stoppedMember;

    @Autowired
    private ConfiguredRateLimiterService contextLimiter;

    @Autowired
    private HazelcastInstance clusterHazelcastInstance;

    @Autowired
    private RateLimiterHazelcastMapConfigurationProvider hazelcastMapConfigurationProvider;

    private final Map<String, String> party = Map.of("partyTo", "party-" + UUID.randomUUID());

    /** A member that has already shut down, as a node's member is while the node stops. */
    @BeforeAll
    static void stopAMember() {
        stoppedMember = Hazelcast.newHazelcastInstance(memberConfiguration("rate-limiter-stopped-" + UUID.randomUUID()));
        stoppedMember.shutdown();
    }

    @BeforeEach
    void limitTheTestParty() {
        limitParty(DEFAULT_DOMAIN);
    }

    /** The context's limiter accepts a party's submissions up to its rule's limit and rejects the next one. */
    @Test
    void contextLimiterEnforcesASubmissionRule() {
        assertAcceptedTimes(contextLimiter, DEFAULT_DOMAIN, PARTY_LIMIT);

        assertQuotaExhausted(submit(contextLimiter, DEFAULT_DOMAIN));
    }

    /**
     * Raising the limit reloads the domain's configuration, but the context keeps its limiter and the quota in it:
     * the two submissions already counted still count, so only one more is accepted.
     */
    @Test
    void quotaUsedBeforeAConfigurationChangeStillCounts() {
        assertAcceptedTimes(contextLimiter, DEFAULT_DOMAIN, PARTY_LIMIT);

        changeProperty(PARTY_RULE + ".limit", Long.toString(PARTY_LIMIT + 1));

        assertAcceptedTimes(contextLimiter, DEFAULT_DOMAIN, 1);
        assertQuotaExhausted(submit(contextLimiter, DEFAULT_DOMAIN));
    }

    /** The same rule in another domain has a quota of its own: using it up in one domain leaves the other's whole. */
    @Test
    void domainsHaveIndependentQuotas() {
        limitParty(RED);
        assertAcceptedTimes(contextLimiter, DEFAULT_DOMAIN, PARTY_LIMIT);
        assertQuotaExhausted(submit(contextLimiter, DEFAULT_DOMAIN));

        assertAcceptedTimes(contextLimiter, RED, PARTY_LIMIT);
    }

    /**
     * Outside a cluster deployment there is no Hazelcast instance. Selecting Hazelcast storage is then a
     * configuration error, which the storage failure action doesn't bypass, whatever its value.
     */
    @ParameterizedTest
    @EnumSource(RateLimiterStorageFailureAction.class)
    void hazelcastStorageOutsideAClusterIsAConfigurationError(RateLimiterStorageFailureAction action) {
        useHazelcastStorage();
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, action.name());
        ConfiguredRateLimiterService limiterWithoutCluster = nodeLimiter(null);

        DomibusRateLimitException failure = assertThrows(DomibusRateLimitException.class,
                () -> submit(limiterWithoutCluster, DEFAULT_DOMAIN));

        assertFalse(failure instanceof DomibusRateLimitStorageException);
        assertTrue(failure.getMessage().contains("needs a cluster deployment"), failure.getMessage());
    }

    /**
     * With Hazelcast storage, the nodes of a cluster count a domain's submissions in the same map. Once the context's
     * limiter has used the quota, the limiter of another node on the same cluster rejects the next submission.
     */
    @Test
    void hazelcastStorageSharesADomainsQuotaBetweenNodes() {
        useHazelcastStorage();
        ConfiguredRateLimiterService otherNode = nodeLimiter(clusterHazelcastInstance);

        assertAcceptedTimes(contextLimiter, DEFAULT_DOMAIN, PARTY_LIMIT);

        assertQuotaExhausted(submit(otherNode, DEFAULT_DOMAIN));
    }

    /**
     * A Hazelcast outage on a domain's first request, while its map is opened, is a storage failure like one during an
     * acquisition. Under ALLOW the submission is admitted without a quota check.
     */
    @Test
    void hazelcastOutageOnFirstUseIsAllowedUnverifiedUnderAllow() {
        useHazelcastStorage();
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, RateLimiterStorageFailureAction.ALLOW.name());

        RateLimiterEvaluationResult result = submit(nodeLimiter(stoppedMember), DEFAULT_DOMAIN);

        assertTrue(result.isAccepted());
        assertEquals(RateLimitOutcome.ALLOWED_UNVERIFIED, result.getDecisions().get(0).getOutcome());
    }

    /** The same outage under REJECT rejects the submission with a storage failure, not with a raw Hazelcast error. */
    @Test
    void hazelcastOutageOnFirstUseIsAStorageFailureUnderReject() {
        useHazelcastStorage();
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE_FAILURE_ACTION, RateLimiterStorageFailureAction.REJECT.name());

        DomibusRateLimitStorageException failure = assertThrows(DomibusRateLimitStorageException.class,
                () -> submit(nodeLimiter(stoppedMember), DEFAULT_DOMAIN));

        assertInstanceOf(HazelcastInstanceNotActiveException.class, failure.getCause());
    }

    /** Enables the limiter in the domain with one rule for the test's party. Each accepted submission is reserved in storage. */
    private void limitParty(Domain domain) {
        changeProperty(domain, DOMIBUS_RATE_LIMITER_ENABLED, "true");
        changeProperty(domain, SUBMISSION_GLOBAL_RULE + ".enabled", "false");
        changeProperty(domain, PARTY_RULE, "Submissions to one test party");
        changeProperty(domain, PARTY_RULE + ".enabled", "true");
        changeProperty(domain, PARTY_RULE + ".direction", RateLimitDirection.SUBMISSION.getKey());
        changeProperty(domain, PARTY_RULE + ".match", "[partyTo=" + party.get("partyTo") + "]");
        changeProperty(domain, PARTY_RULE + ".limit", Long.toString(PARTY_LIMIT));
        changeProperty(domain, PARTY_RULE + ".lease.batch.units", "1");
    }

    /**
     * Selects Hazelcast storage, with time for the cluster's first operations. The map stays the domain's default:
     * the context keeps a domain's storage on the map it opened first, and the test's party keeps its quota apart.
     */
    private void useHazelcastStorage() {
        changeProperty(DOMIBUS_RATE_LIMITER_STORAGE, RateLimiterStorageType.HAZELCAST.getKey());
        changeProperty(DOMIBUS_RATE_LIMITER_ACQUIRE_TIMEOUT_MILLIS, "10000");
    }

    /**
     * The limiter of another Domibus node: a provider of its own, on the given Hazelcast instance. Without one (null),
     * the node is not part of a cluster deployment.
     */
    private ConfiguredRateLimiterService nodeLimiter(HazelcastInstance hazelcastInstance) {
        DomainRateLimiterServiceProvider provider = new DomainRateLimiterServiceProvider(hazelcastMapConfigurationProvider, hazelcastInstance);
        return new ConfiguredRateLimiterService(rateLimiterConfigurationProvider, provider, domainContextProvider);
    }

    private RateLimiterEvaluationResult submit(ConfiguredRateLimiterService limiter, Domain domain) {
        return limiter.tryConsume(domain, RateLimitDirection.SUBMISSION, party);
    }

    private void assertAcceptedTimes(ConfiguredRateLimiterService limiter, Domain domain, long times) {
        for (long submission = 1; submission <= times; submission++) {
            assertTrue(submit(limiter, domain).isAccepted(), "Submission " + submission + " in domain " + domain + " must be accepted");
        }
    }

    private void assertQuotaExhausted(RateLimiterEvaluationResult result) {
        assertFalse(result.isAccepted());
        assertEquals(PARTY_RULE_NAME, result.getRejectedDecision().getRuleId());
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, result.getRejectedDecision().getOutcome());
    }
}
