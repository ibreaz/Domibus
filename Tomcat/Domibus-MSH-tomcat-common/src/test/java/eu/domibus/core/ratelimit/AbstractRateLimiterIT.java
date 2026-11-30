package eu.domibus.core.ratelimit;

import com.hazelcast.config.Config;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.property.DomibusPropertyResourceHelper;
import eu.domibus.core.property.PropertyOperationExecutor;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;

/**
 * Base for rate limiter ITs that configure the limiter through the shared context's property manager and
 * child-property creation API. Every change reaches the real listener, which reloads the domain's configuration.
 * The changed properties are restored after each test, because the context is shared with all other ITs.
 * <p>
 * The tests build their own limiter around the context's configuration, with a fixed clock and the storage
 * they select, so quota doesn't carry over between tests. The context's own limiter is checked by
 * {@link DomainRateLimiterServiceProviderIT}.
 *
 * @author Ionut Breaz
 */
abstract class AbstractRateLimiterIT extends AbstractTomcatTestIT {

    protected static final Domain DEFAULT_DOMAIN = DomainService.DEFAULT_DOMAIN;

    protected static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC);

    @Autowired
    protected RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider;

    @Autowired
    private DomibusPropertyResourceHelper domibusPropertyResourceHelper;

    @Autowired
    private PropertyOperationExecutor propertyOperationExecutor;

    /** Values each changed property had before the test, in the order of the changes; null when it wasn't set. */
    private final Map<DomainProperty, String> originalValues = new LinkedHashMap<>();

    /**
     * Restores every changed property, even when one of them fails, so the next test doesn't start from a changed
     * context; the first failure is then rethrown, with the others suppressed in it.
     */
    @AfterEach
    void restoreChangedProperties() {
        List<RuntimeException> failures = new ArrayList<>();
        for (Map.Entry<DomainProperty, String> original : originalValues.entrySet()) {
            try {
                restore(original.getKey(), original.getValue());
            } catch (RuntimeException failure) {
                failures.add(failure);
            }
        }
        originalValues.clear();
        if (!failures.isEmpty()) {
            failures.subList(1, failures.size()).forEach(failures.get(0)::addSuppressed);
            throw failures.get(0);
        }
    }

    protected void changeProperty(String name, String value) {
        changeProperty(DEFAULT_DOMAIN, name, value);
    }

    protected void changeProperty(Domain domain, String name, String value) {
        DomainProperty property = new DomainProperty(domain, name);
        String currentValue = domibusPropertyProvider.getProperty(domain, name);
        // Not putIfAbsent: it would replace a recorded null, losing that the property wasn't set before the test.
        if (!originalValues.containsKey(property)) {
            originalValues.put(property, currentValue);
        }
        if (currentValue == null && name.startsWith(DOMIBUS_RATE_LIMITER_RULE + ".")) {
            // New dynamic properties must be created explicitly before the property manager can update them.
            String relativeName = name.substring(DOMIBUS_RATE_LIMITER_RULE.length() + 1);
            propertyOperationExecutor.execute(domain, () -> {
                domibusPropertyResourceHelper.createChildProperties(DOMIBUS_RATE_LIMITER_RULE, relativeName,
                        Map.of("[ruleProperty]", value), true);
            });
            return;
        }
        domibusPropertyProvider.setProperty(domain, name, value);
    }

    protected ConfiguredRateLimiterService configuredService() {
        return configuredService(new DefaultRateLimiterService(new InMemoryRateLimiterStorage(), FIXED_CLOCK, 1000L));
    }

    /** Builds a configured service using the supplied limiter for local storage. */
    protected ConfiguredRateLimiterService configuredService(RateLimiterService limiter) {
        return configuredService(RateLimiterStorageType.LOCAL, limiter);
    }

    /** Registers the test limiter under the storage strategy selected by the domain properties. */
    protected ConfiguredRateLimiterService configuredService(RateLimiterStorageType storageType, RateLimiterService limiter) {
        FixedRateLimiterServiceProvider provider = new FixedRateLimiterServiceProvider(Map.of(storageType, limiter));
        return new ConfiguredRateLimiterService(rateLimiterConfigurationProvider, provider, domainContextProvider);
    }

    /**
     * Configures a loopback-only Hazelcast test member on an ephemeral port. Callers use a unique cluster name
     * for isolation and may supply an explicit TCP seed when a scenario needs a second member.
     */
    static Config memberConfiguration(String clusterName) {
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

    private void restore(DomainProperty property, String originalValue) {
        if (originalValue == null && property.name().startsWith(DOMIBUS_RATE_LIMITER_RULE + ".")) {
            String relativeName = property.name().substring(DOMIBUS_RATE_LIMITER_RULE.length() + 1);
            propertyOperationExecutor.execute(property.domain(), () -> {
                domibusPropertyResourceHelper.deleteChildProperties(DOMIBUS_RATE_LIMITER_RULE, relativeName, true);
            });
            return;
        }
        String value = originalValue;
        if (value == null) {
            value = "";
        }
        domibusPropertyProvider.setProperty(property.domain(), property.name(), value);
    }

    private record DomainProperty(Domain domain, String name) {
    }
}
