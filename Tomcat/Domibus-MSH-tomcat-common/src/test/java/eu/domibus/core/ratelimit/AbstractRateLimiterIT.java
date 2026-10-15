package eu.domibus.core.ratelimit;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.ratelimit.RateLimiterService;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Base for rate limiter ITs that configure the limiter through the Domibus property provider of the shared test
 * context. Every property change goes through the real change listener, which reloads the domain's configuration.
 * The changed properties are restored after each test, because the context is shared with all other ITs.
 * <p>
 * The limiter service itself is not a Spring bean yet, so it is built around the context's configuration
 * with local storage and a fixed clock.
 *
 * @author Ionut Breaz
 */
abstract class AbstractRateLimiterIT extends AbstractTomcatTestIT {

    protected static final Domain DEFAULT_DOMAIN = DomainService.DEFAULT_DOMAIN;
    protected static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC);

    @Autowired
    protected RateLimiterConfigurationProviderImpl rateLimiterConfigurationProvider;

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
        // Not putIfAbsent: it would replace a recorded null, losing that the property wasn't set before the test.
        if (!originalValues.containsKey(property)) {
            originalValues.put(property, domibusPropertyProvider.getProperty(domain, name));
        }
        domibusPropertyProvider.setProperty(domain, name, value);
    }

    protected ConfiguredRateLimiterService configuredService() {
        return configuredService(new DefaultRateLimiterService(new InMemoryRateLimiterStorage(), FIXED_CLOCK, 1000L));
    }

    protected ConfiguredRateLimiterService configuredService(RateLimiterService limiter) {
        return new ConfiguredRateLimiterService(rateLimiterConfigurationProvider,
                new RateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL, limiter)), domainContextProvider);
    }

    private void restore(DomainProperty property, String originalValue) {
        String value = originalValue;
        if (value == null) {
            // A property can't be removed: a rule the test added is left disabled, and its other values blank,
            // which the limiter reads as not set, so a later test defining the same rule starts from defaults.
            value = property.name().endsWith(".enabled") ? "false" : "";
        }
        domibusPropertyProvider.setProperty(property.domain(), property.name(), value);
    }

    private record DomainProperty(Domain domain, String name) {
    }
}
