package eu.domibus.core.ratelimit.hazelcast;

import com.hazelcast.config.Config;
import com.hazelcast.config.EvictionPolicy;
import com.hazelcast.config.MapConfig;
import com.hazelcast.config.NearCacheConfig;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.map.listener.EntryExpiredListener;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ratelimit.DomibusRateLimitException;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.api.ratelimit.RateLimitCostType;
import eu.domibus.api.ratelimit.RateLimitDirection;
import eu.domibus.api.ratelimit.RateLimitKey;
import eu.domibus.api.ratelimit.RateLimitOutcome;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.ratelimit.DefaultRateLimiterService;
import eu.domibus.core.ratelimit.RateLimiterClusterState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the production map factory against embedded Hazelcast members.
 */
@Timeout(120)
class RateLimiterHazelcastMapIT extends AbstractTomcatTestIT {

    private static HazelcastInstance member;

    @BeforeAll
    static void startMember() {
        member = Hazelcast.newHazelcastInstance(memberConfiguration("limiter-map-it-" + UUID.randomUUID()));
    }

    @AfterAll
    static void stopMember() {
        if (member != null) {
            member.shutdown();
        }
    }

    @Test
    void productionMapHasNoCapacityEvictionAndOneSynchronousBackup() {
        String name = "limiter-map-" + UUID.randomUUID();
        RateLimiterHazelcastMapConfiguration configuration = RateLimiterHazelcastMapConfiguration.builder()
                .mapName(name).backupCount(1).timeToLiveSeconds(3600).maxIdleSeconds(3600).build();

        new RateLimiterHazelcastMapFactory(member).createRateLimiterMap(configuration);

        MapConfig actual = member.getConfig().findMapConfig(name);
        assertEquals(EvictionPolicy.NONE, actual.getEvictionConfig().getEvictionPolicy());
        assertEquals(1, actual.getBackupCount());
        assertEquals(0, actual.getAsyncBackupCount());
        assertNull(actual.getNearCacheConfig());
    }

    @Test
    void refusesExistingMapWithoutBackupInsteadOfSilentlyReusingIt() {
        String name = "unprotected-" + UUID.randomUUID();
        member.getConfig().addMapConfig(new MapConfig(name).setBackupCount(0));
        RateLimiterHazelcastMapConfiguration configuration = RateLimiterHazelcastMapConfiguration.builder()
                .mapName(name).backupCount(1).timeToLiveSeconds(3600).maxIdleSeconds(3600).build();

        assertThrows(DomibusRateLimitException.class,
                () -> new RateLimiterHazelcastMapFactory(member).createRateLimiterMap(configuration));
    }

    @Test
    void rejectsALongerRuleBeforeItCanReserveAgainstShortMapRetention() {
        RateLimiterHazelcastMapConfiguration settings = mapSettings("retention-" + UUID.randomUUID(), 311, 0);
        RateLimiterService service = service(member, settings);
        RateLimitKey key = RateLimitKey.global("blue", RateLimitDirection.RECEIVING);

        assertThrows(DomibusRateLimitException.class, () -> service.tryConsume(key, rule(300_001, 5_000)));
        assertTrue(service.tryConsume(key, rule(300_000, 5_000)).isAccepted());
    }

    @ParameterizedTest
    @ValueSource(strings = {"eviction", "asyncBackup", "nearCache", "ttl", "idle"})
    void refusesIncompatibleExistingMapSettings(String incompatibleSetting) {
        String name = "incompatible-" + UUID.randomUUID();
        MapConfig existing = new MapConfig(name).setBackupCount(1)
                .setTimeToLiveSeconds(3600).setMaxIdleSeconds(3600);
        switch (incompatibleSetting) {
            case "eviction" -> existing.getEvictionConfig().setEvictionPolicy(EvictionPolicy.LRU);
            case "asyncBackup" -> existing.setAsyncBackupCount(1);
            case "nearCache" -> existing.setNearCacheConfig(new NearCacheConfig());
            case "ttl" -> existing.setTimeToLiveSeconds(60);
            case "idle" -> existing.setMaxIdleSeconds(60);
            default -> throw new AssertionError(incompatibleSetting);
        }
        member.getConfig().addMapConfig(existing);

        assertThrows(DomibusRateLimitException.class,
                () -> new RateLimiterHazelcastMapFactory(member).createRateLimiterMap(mapSettings(name, 3600, 3600)));
    }

    @Test
    void validatesWildcardConfigurationInsteadOfAssumingNewSettingsWereApplied() {
        String prefix = "wildcard-" + UUID.randomUUID();
        member.getConfig().addMapConfig(new MapConfig(prefix + "*").setBackupCount(0));

        assertThrows(DomibusRateLimitException.class,
                () -> service(member, mapSettings(prefix + "-domain", 0, 0)));
    }

    @Test
    void doesNotReconfigureAMapOpenedWithFallbackSettings() {
        String name = "fallback-" + UUID.randomUUID();
        member.getMap(name);

        assertThrows(DomibusRateLimitException.class,
                () -> service(member, mapSettings(name, 3600, 3600)));
    }

    @Test
    void otherDomainsCannotShortenRetentionOrResetExistingQuota() {
        String name = "shared-" + UUID.randomUUID();
        RateLimiterService blue = service(member, mapSettings(name, 3600, 3600));
        RateLimitKey key = RateLimitKey.global("blue", RateLimitDirection.RECEIVING);
        RateLimitConfiguration rule = rule(300_000, 5_000);
        assertTrue(blue.tryConsume(key, rule, 5).isAccepted());

        assertThrows(DomibusRateLimitException.class, () -> service(member, mapSettings(name, 311, 311)));

        RateLimiterService anotherNode = service(member, mapSettings(name, 3600, 3600));
        assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, anotherNode.tryConsume(key, rule).getOutcome());
        assertTrue(anotherNode.tryConsume(RateLimitKey.global("red", RateLimitDirection.RECEIVING), rule).isAccepted());
    }

    @Test
    void noCapacityEvictionResetsEarlierKeys() {
        RateLimiterService limiter = service(member, mapSettings("many-keys-" + UUID.randomUUID(), 0, 0));
        RateLimitConfiguration rule = rule(300_000, 5_000);
        for (int i = 0; i < 200; i++) {
            assertTrue(limiter.tryConsume(RateLimitKey.global("domain-" + i, RateLimitDirection.RECEIVING), rule, 5).isAccepted());
        }
        for (int i = 0; i < 200; i++) {
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED,
                    limiter.tryConsume(RateLimitKey.global("domain-" + i, RateLimitDirection.RECEIVING), rule).getOutcome());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void entriesStillExpireWhenCapacityEvictionIsDisabled(boolean ttlExpiration) throws InterruptedException {
        RateLimiterHazelcastMapConfiguration settings = mapSettings("expiring-" + UUID.randomUUID(),
                ttlExpiration ? 4 : 0, ttlExpiration ? 0 : 4);
        IMap<String, RateLimiterClusterState> map = new RateLimiterHazelcastMapFactory(member).createRateLimiterMap(settings);
        CountDownLatch expired = new CountDownLatch(1);
        UUID listenerId = map.addEntryListener(
                (EntryExpiredListener<String, RateLimiterClusterState>) event -> expired.countDown(), false);
        try {
            RateLimiterService limiter = new DefaultRateLimiterService(new HazelcastRateLimiterStorage(member, settings), Clock.systemUTC(), 5_000L);
            RateLimitConfiguration rule = rule(1000, 1000);
            RateLimitKey key = RateLimitKey.global("blue", RateLimitDirection.RECEIVING);
            assertTrue(limiter.tryConsume(key, rule, 5).isAccepted());
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, limiter.tryConsume(key, rule).getOutcome());

            // Wait for Hazelcast's expiration event without reads that would refresh max-idle.
            assertTrue(expired.await(20, TimeUnit.SECONDS), "The inactive reservation entry should expire");
            assertTrue(limiter.tryConsume(key, rule, 5).isAccepted());
        } finally {
            map.removeEntryListener(listenerId);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reservationsSurviveOwnerDepartureAndRejoin(boolean abrupt) {
        String clusterName = "limiter-backup-it-" + UUID.randomUUID();
        HazelcastInstance first = Hazelcast.newHazelcastInstance(memberConfiguration(clusterName));
        HazelcastInstance second = null;
        HazelcastInstance replacement = null;
        try {
            second = Hazelcast.newHazelcastInstance(joiningConfiguration(clusterName, first));
            await().atMost(Duration.ofSeconds(30)).until(() -> first.getCluster().getMembers().size() == 2);
            String name = "backed-up-" + UUID.randomUUID();
            RateLimiterHazelcastMapConfiguration settings = mapSettings(name, 0, 0);
            new RateLimiterHazelcastMapFactory(first).createRateLimiterMap(settings);
            new RateLimiterHazelcastMapFactory(second).createRateLimiterMap(settings);
            await().atMost(Duration.ofSeconds(30)).until(() -> first.getPartitionService().isClusterSafe());

            RateLimitConfiguration rule = RateLimitConfiguration.builder().ruleId("backup-test").limit(5)
                    .windowMillis(300_000).bucketMillis(5_000).maxBuckets(10000)
                    .maxLeaseUnits(5).maxLeasePercentage(100).leaseTtlMillis(5000)
                    .costType(RateLimitCostType.REQUEST_COUNT).build();
            RateLimitKey key = RateLimitKey.global("blue", RateLimitDirection.RECEIVING);
            boolean firstOwnsKey = first.getCluster().getLocalMember().equals(
                    first.getPartitionService().getPartition(key.toStorageKey(rule)).getOwner());
            HazelcastInstance owner = firstOwnsKey ? first : second;
            HazelcastInstance survivor = firstOwnsKey ? second : first;

            // Four tokens remain unused on the departing node, but all five reservations must survive.
            assertEquals(4, service(owner, settings).tryConsume(key, rule).getRemainingLocalUnits());
            assertTrue(owner.getPartitionService().forceLocalMemberToBeSafe(30, TimeUnit.SECONDS));
            if (abrupt) {
                owner.getLifecycleService().terminate();
            } else {
                owner.shutdown();
            }
            await().atMost(Duration.ofSeconds(30)).until(() -> survivor.getCluster().getMembers().size() == 1);
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service(survivor, settings).tryConsume(key, rule).getOutcome());

            replacement = Hazelcast.newHazelcastInstance(joiningConfiguration(clusterName, survivor));
            await().atMost(Duration.ofSeconds(30)).until(() -> survivor.getCluster().getMembers().size() == 2
                    && survivor.getPartitionService().isClusterSafe());
            assertEquals(RateLimitOutcome.QUOTA_EXHAUSTED, service(replacement, settings).tryConsume(key, rule).getOutcome());
        } finally {
            if (replacement != null) {
                replacement.shutdown();
            }
            if (second != null && second.getLifecycleService().isRunning()) {
                second.shutdown();
            }
            if (first.getLifecycleService().isRunning()) {
                first.shutdown();
            }
        }
    }

    private static Config joiningConfiguration(String clusterName, HazelcastInstance seed) {
        Config config = memberConfiguration(clusterName);
        config.getNetworkConfig().getJoin().getTcpIpConfig()
                .addMember("127.0.0.1:" + seed.getCluster().getLocalMember().getAddress().getPort());
        return config;
    }

    private static RateLimiterHazelcastMapConfiguration mapSettings(String name, int ttl, int idle) {
        return RateLimiterHazelcastMapConfiguration.builder().mapName(name).backupCount(1)
                .timeToLiveSeconds(ttl).maxIdleSeconds(idle).build();
    }

    private static RateLimitConfiguration rule(long window, long bucket) {
        return RateLimitConfiguration.builder().ruleId("test").limit(5).windowMillis(window).bucketMillis(bucket)
                .maxBuckets(10_000).maxLeaseUnits(1).maxLeasePercentage(100).leaseTtlMillis(1_000)
                .costType(RateLimitCostType.REQUEST_COUNT).build();
    }

    private static RateLimiterService service(HazelcastInstance instance, RateLimiterHazelcastMapConfiguration settings) {
        return new DefaultRateLimiterService(new HazelcastRateLimiterStorage(instance, settings),
                Clock.fixed(Instant.ofEpochMilli(100_000), ZoneOffset.UTC), 5_000L);
    }

    private static Config memberConfiguration(String clusterName) {
        Config config = new Config().setClusterName(clusterName);
        config.setProperty("hazelcast.phone.home.enabled", "false");
        config.setProperty("hazelcast.shutdownhook.enabled", "false");
        config.setProperty("hazelcast.wait.seconds.before.join", "0");
        config.setProperty("hazelcast.operation.thread.count", "2");
        config.setProperty("hazelcast.operation.generic.thread.count", "2");
        config.setProperty("hazelcast.io.input.thread.count", "1");
        config.setProperty("hazelcast.io.output.thread.count", "1");
        config.setProperty("hazelcast.partition.count", "17");
        config.getNetworkConfig().setPort(0).setPortAutoIncrement(false);
        config.getNetworkConfig().getInterfaces().setEnabled(true).addInterface("127.0.0.1");
        config.getNetworkConfig().getJoin().getAutoDetectionConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getMulticastConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getTcpIpConfig().setEnabled(true);
        return config;
    }
}
