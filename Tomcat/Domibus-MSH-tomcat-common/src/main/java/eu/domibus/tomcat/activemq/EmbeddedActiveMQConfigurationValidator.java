package eu.domibus.tomcat.activemq;

import eu.domibus.api.property.DomibusPropertyException;
import org.apache.activemq.util.URISupport;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.env.Environment;
import org.springframework.util.PlaceholderResolutionException;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Validates the shared-store embedded broker configuration before XBean can start the broker.
 * Filesystem lock reliability and uniqueness of node-local settings must also be checked at deployment time.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class EmbeddedActiveMQConfigurationValidator {

    private final Environment environment;

    EmbeddedActiveMQConfigurationValidator(Environment environment) {
        this.environment = environment;
    }

    void validate() {
        required(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE);
        if (!environment.getProperty(ACTIVE_MQ_EMBEDDED_MASTER_SLAVE_ENABLED, Boolean.class, false)) {
            return;
        }

        if (!environment.getProperty(ACTIVE_MQ_PERSISTENT, Boolean.class, false)) {
            throw invalid(ACTIVE_MQ_PERSISTENT, "must be true for shared-store embedded HA");
        }
        required(ACTIVE_MQ_EMBEDDED_DATA_DIRECTORY);
        required(ACTIVE_MQ_EMBEDDED_KAHADB_DIRECTORY);
        required("catalina.base"); // The bundled XML keeps disposable broker data local to each Tomcat instance.

        String brokerName = required(ACTIVE_MQ_EMBEDDED_BROKER_NAME);
        if (!brokerName.matches("[a-zA-Z0-9_.-]+")) {
            throw invalid(ACTIVE_MQ_EMBEDDED_BROKER_NAME,
                    "must resolve to one local broker name containing only letters, digits, '.', '_' or '-'; not a comma-separated list");
        }

        URI bind = uri(ACTIVE_MQ_EMBEDDED_BIND_URI);
        if (bind.getHost() == null || bind.getPort() <= 0 || "vm".equals(bind.getScheme()) || "failover".equals(bind.getScheme())) {
            throw invalid(ACTIVE_MQ_EMBEDDED_BIND_URI, "must be a local network listener URI, for example tcp://0.0.0.0:61616; not a client failover URI");
        }
        URI client = uri(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI);
        try {
            URI[] endpoints = URISupport.parseComposite(client).getComponents();
            if (!"failover".equals(client.getScheme()) || endpoints.length < 2
                    || Arrays.stream(endpoints).distinct().count() < 2
                    || Arrays.stream(endpoints).anyMatch(endpoint -> endpoint.getHost() == null || endpoint.getPort() <= 0
                        || "0.0.0.0".equals(endpoint.getHost()) || "vm".equals(endpoint.getScheme()))) {
                throw invalid(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "must be a failover URI with at least two distinct, reachable broker endpoints");
            }
        } catch (URISyntaxException e) {
            throw invalid(ACTIVE_MQ_TRANSPORT_CONNECTOR_URI, "must be a valid failover URI");
        }

        List<String> names = commaSeparated(ACTIVE_MQ_BROKER_NAME);
        List<String> urls = commaSeparated(ACTIVE_MQ_JMXURL);
        if (names.size() < 2 || names.size() != urls.size() || names.stream().distinct().count() != names.size()
                || names.stream().anyMatch(StringUtils::isBlank) || urls.stream().anyMatch(StringUtils::isBlank)
                || !names.contains(brokerName)) {
            throw invalid(ACTIVE_MQ_BROKER_NAME, "must list all HA broker names, including this node's activeMQ.embedded.brokerName, in the same order as activeMQ.JMXURL");
        }
    }

    private List<String> commaSeparated(String property) {
        return Arrays.stream(required(property).split(",", -1)).map(String::trim).toList();
    }

    private URI uri(String property) {
        try {
            return new URI(required(property));
        } catch (URISyntaxException e) {
            // Do not echo URI values: they may contain credentials.
            throw invalid(property, "must be a valid URI");
        }
    }

    private String required(String property) {
        String value;
        try {
            value = environment.getProperty(property);
        } catch (PlaceholderResolutionException e) {
            throw unresolved(property, e);
        }
        if (StringUtils.isBlank(value)) {
            throw invalid(property, "must be configured when the embedded broker is enabled"
                    + " (HA additionally requires explicit local identity, bind address and shared-store directories)");
        }
        return value;
    }

    private DomibusPropertyException unresolved(String property, PlaceholderResolutionException exception) {
        String placeholder = exception.getPlaceholder();
        String message = "Cannot resolve " + property + ": ";
        if (ACTIVE_MQ_EMBEDDED_BROKER_NAME.equals(property) && "domibus.node.id".equals(placeholder)
                && !environment.containsProperty("domibus.node.id")) {
            message += "domibus.node.id is undefined. Configure a unique -Ddomibus.node.id value in each Tomcat's local JVM settings.";
        } else {
            message += "placeholder '" + placeholder + "' could not be resolved. Check the referenced property in the configuration or local JVM settings.";
        }
        // Do not retain the Spring exception: its message includes property values, potentially URI credentials.
        return new DomibusPropertyException(message);
    }

    private DomibusPropertyException invalid(String property, String explanation) {
        return new DomibusPropertyException(property + " " + explanation);
    }
}
