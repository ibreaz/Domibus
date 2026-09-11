package eu.domibus.tomcat.activemq;

import eu.domibus.tomcat.activemq.condition.EmbeddedActiveMQCondition;
import org.apache.activemq.broker.region.BaseDestination;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;

import java.io.File;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Computes values consumed by the bundled embedded broker XML before broker startup.
 * The XML child context references these beans in the parent Domibus context.
 *
 * <p>Class-level {@link Lazy} defers creation of all beans declared here until they are requested.
 * This preserves compatibility with custom embedded XML that defines its own broker settings and
 * policies without referencing these beans. Eager initialization would resolve their settings
 * unnecessarily and could fail startup because a broker-name or directory property is missing,
 * even though the custom XML does not need that property.</p>
 *
 * <p>The bundled XML references these beans, so their values are still computed while the XML
 * context creates the broker, before broker startup. Lazy initialization does not make the broker
 * start asynchronously; that is controlled separately by ActiveMQ's startAsync setting.</p>
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Configuration
@Conditional(EmbeddedActiveMQCondition.class)
@Lazy
public class EmbeddedActiveMQXmlConfiguration {

    private final Environment environment;

    public EmbeddedActiveMQXmlConfiguration(Environment environment) {
        this.environment = environment;
    }

    /** Uses the local embedded name, falling back to the legacy single-broker name only when absent. */
    @Bean
    public String domibusEmbeddedBrokerName() {
        return resolvePropertyWithLegacyFallback(ACTIVE_MQ_EMBEDDED_BROKER_NAME, ACTIVE_MQ_BROKER_NAME);
    }

    /** A listener URI, not the client failover URI; the legacy client property is a standalone fallback. */
    @Bean
    public String domibusEmbeddedBindUri() {
        return resolvePropertyWithLegacyFallback(ACTIVE_MQ_EMBEDDED_BIND_URI, ACTIVE_MQ_TRANSPORT_CONNECTOR_URI);
    }

    /** Retains the legacy work/config location layout unless an embedded data directory is supplied. */
    @Bean
    public String domibusEmbeddedDataDirectory() {
        return resolveDirectory(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY, "work/activemq_data");
    }

    /** Resolves the message-store directory independently from the general broker data directory. */
    @Bean
    public String domibusEmbeddedKahadbDirectory() {
        return resolveDirectory(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY, "work/kahadb");
    }

    /** Keeps disposable data under the local Tomcat base, retaining work/config fallbacks for standalone use. */
    @Bean
    public String domibusEmbeddedTmpDataDirectory() {
        String base = environment.getProperty("catalina.base");
        return new File(base != null ? base : resolveWorkLocation(), "temp/activemq").getPath();
    }

    /** Enables non-blocking standby startup only when embedded shared-store master/slave is explicitly enabled. */
    @Bean
    public Boolean domibusEmbeddedStartAsync() {
        return environment.getProperty(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, Boolean.class, false);
    }

    /** Preserves the legacy rule that non-positive browse sizes leave ActiveMQ's default in effect. */
    @Bean
    public Integer domibusMaxBrowsePageSize() {
        int configuredSize = environment.getProperty(DOMIBUS_JMS_QUEUE_MAX_BROWSE_SIZE, Integer.class, 10000);
        return configuredSize > 0 ? configuredSize : BaseDestination.MAX_BROWSE_PAGE_SIZE;
    }

    /**
     * Shares the scheduler store across HA candidates with different broker names, while retaining
     * the broker-name subdirectory for standalone installations with existing scheduled messages.
     * Returns a filesystem path for ActiveMQ's string-valued schedulerDirectory attribute.
     */
    @Bean
    public String domibusEmbeddedSchedulerDirectory() {
        String dataDirectory = domibusEmbeddedDataDirectory();
        if (domibusEmbeddedStartAsync()) {
            return new File(dataDirectory, "scheduler").getPath();
        }

        String brokerName = domibusEmbeddedBrokerName();
        if (brokerName.isEmpty()) {
            // Preserve the previous scheduler expression's empty-name fallback for standalone XML.
            brokerName = environment.getRequiredProperty(ACTIVE_MQ_BROKER_NAME);
        }
        return new File(dataDirectory, brokerName + "/scheduler").getPath();
    }

    /**
     * Falls back only when the embedded property is absent (null), matching the legacy placeholder semantics.
     * Explicit empty or whitespace-only values are preserved, not treated as omitted. Using a blank check
     * would change standalone configuration behaviour for both the broker name and the bind URI.
     * Preserving a value here does not make it valid: master/slave validation rejects missing or blank
     * embedded settings before the broker XML is loaded.
     */
    private String resolvePropertyWithLegacyFallback(String property, String legacyProperty) {
        String value = environment.getProperty(property);
        return value != null ? value : environment.getRequiredProperty(legacyProperty);
    }

    /** Applies the same absent-only fallback rule, joining the default path without duplicate separators. */
    private String resolveDirectory(String property, String legacyRelativePath) {
        String directory = environment.getProperty(property);
        return directory != null ? directory : new File(resolveWorkLocation(), legacyRelativePath).getPath();
    }

    private String resolveWorkLocation() {
        String workLocation = environment.getProperty("domibus.work.location");
        return workLocation != null ? workLocation : environment.getRequiredProperty(DOMIBUS_CONFIG_LOCATION);
    }
}
