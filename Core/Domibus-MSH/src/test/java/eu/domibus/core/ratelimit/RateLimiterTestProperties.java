package eu.domibus.core.ratelimit;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ratelimit.RateLimiterService;
import eu.domibus.core.multitenancy.DomainContextProviderImpl;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.property.DomibusPropertyMetadataMapper;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManagerImpl;
import eu.domibus.core.property.NestedPropertiesManager;
import eu.domibus.core.property.PrimitivePropertyTypesManager;
import eu.domibus.core.property.PropertyProviderDispatcher;
import eu.domibus.core.property.PropertyProviderHelper;
import eu.domibus.core.property.PropertyRetrieveManager;
import org.mapstruct.factory.Mappers;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_GENERAL_SCHEMA;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_RATE_LIMITER_RULE;

/**
 * Real Domibus property resolution for rate limiter tests: the shipped {@code domibus-default.properties}
 * overlaid by per-test overrides, in multitenant mode so that {@code <domain>.} prefixed values apply.
 * Both property sets stay mutable, so a test can change a value and then notify the change.
 *
 * @author Ionut Breaz
 */
class RateLimiterTestProperties {

    static final Domain BLUE = new Domain("blue", "Blue");
    static final Domain RED = new Domain("red", "Red");
    static final String RECEIVING_RULE = DOMIBUS_RATE_LIMITER_RULE + ".receivingGlobal";

    final Properties defaults = new Properties();
    final Properties overrides = new Properties();
    final DomibusPropertyProvider propertyProvider;

    RateLimiterTestProperties() {
        try (InputStream input = getClass().getResourceAsStream("/config/domibus-default.properties")) {
            if (input == null) {
                throw new IllegalStateException("domibus-default.properties is not on the test classpath");
            }
            defaults.load(input);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        overrides.setProperty(DOMIBUS_DATABASE_GENERAL_SCHEMA, "general");
        overrides.setProperty(DOMIBUS_RATE_LIMITER_ENABLED, "true");

        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new PropertiesPropertySource("test-overrides", overrides));
        environment.getPropertySources().addLast(new PropertiesPropertySource("domibus-defaults", defaults));

        PropertyProviderHelper helper = new PropertyProviderHelper(environment);
        NestedPropertiesManager nestedProperties = new NestedPropertiesManager(environment, helper);
        GlobalPropertyMetadataManagerImpl metadata = new GlobalPropertyMetadataManagerImpl(
                List.of(new CorePropertyMetadataManagerImpl()), List.of(), nestedProperties,
                Mappers.getMapper(DomibusPropertyMetadataMapper.class));
        PropertyRetrieveManager retrieval = new PropertyRetrieveManager(environment, metadata, helper, null, null);
        PropertyProviderDispatcher dispatcher = new PropertyProviderDispatcher(metadata, retrieval, null, null, helper);
        // Only unencrypted property reads are exercised; mutation, vault, and application lifecycle are not wired.
        propertyProvider = new DomibusPropertyProviderImpl(metadata, dispatcher,
                new PrimitivePropertyTypesManager(defaults), nestedProperties, environment, helper,
                null, null, null, null, null);
    }

    /**
     * Defines an enabled receiving rule that matches only messages from {@code domibus-blue}.
     *
     * @return the rule's property prefix
     */
    String defineSpecificRule(String name, long limit) {
        String prefix = DOMIBUS_RATE_LIMITER_RULE + "." + name;
        overrides.setProperty(prefix, "Specific receiving quota");
        overrides.setProperty(prefix + ".enabled", "true");
        overrides.setProperty(prefix + ".direction", "receiving");
        overrides.setProperty(prefix + ".match", "[partyFrom=domibus-blue]");
        overrides.setProperty(prefix + ".limit", Long.toString(limit));
        return prefix;
    }

    /** Removes every shipped rule definition, leaving the domain with no rules at all. */
    void removeShippedRules() {
        defaults.stringPropertyNames().stream()
                .filter(name -> name.startsWith(DOMIBUS_RATE_LIMITER_RULE + "."))
                .forEach(defaults::remove);
    }

    DomainContextProviderImpl domainContextProvider() {
        DomainContextProviderImpl context = new DomainContextProviderImpl();
        ReflectionTestUtils.setField(context, "domibusPropertyProvider", propertyProvider);
        return context;
    }

    RateLimiterConfigurationProviderImpl configurationProvider() {
        return new RateLimiterConfigurationProviderImpl(
                new DomainRateLimiterConfigurationProviderFactory(propertyProvider), domainContextProvider());
    }

    ConfiguredRateLimiterService configuredService(RateLimiterConfigurationProviderImpl provider, RateLimiterService localService) {
        return new ConfiguredRateLimiterService(provider,
                new RateLimiterServiceProvider(Map.of(RateLimiterStorageType.LOCAL, localService)), domainContextProvider());
    }
}
