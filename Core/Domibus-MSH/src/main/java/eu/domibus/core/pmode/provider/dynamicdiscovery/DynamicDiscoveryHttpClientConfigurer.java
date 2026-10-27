package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.europa.ec.dynamicdiscovery.core.fetcher.impl.AbstractFetcherBuilder;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Configures Dynamic Discovery HTTP fetchers using the current domain properties.
 *
 * @since 5.2.2
 * @author Cosmin Baciu
 *
 */
@Component
public class DynamicDiscoveryHttpClientConfigurer {

    private final DomibusPropertyProvider domibusPropertyProvider;

    public DynamicDiscoveryHttpClientConfigurer(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    public <T extends AbstractFetcherBuilder<T>> T configure(T builder) {
        int maxConnectionsTotal = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_TOTAL);
        int maxConnectionsPerRoute = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_PER_ROUTE);
        int connectionRequestTimeout = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_REQUEST_TIMEOUT);
        int connectTimeout = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECT_TIMEOUT);
        int socketTimeout = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_SOCKET_TIMEOUT);
        int responseTimeout = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_RESPONSE_TIMEOUT);
        int connectionKeepAlive = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_KEEP_ALIVE);
        int validateAfterInactivity = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_VALIDATE_AFTER_INACTIVITY);
        int connectionTimeToLive = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_TIME_TO_LIVE);
        int idleTimeout = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_IDLE_TIMEOUT);

        return builder
                .maxConnectionsTotal(maxConnectionsTotal)
                .maxConnectionsPerRoute(maxConnectionsPerRoute)
                .connectionRequestTimeout(Timeout.ofSeconds(connectionRequestTimeout))
                .connectTimeout(Timeout.ofSeconds(connectTimeout))
                .socketTimeout(Timeout.ofSeconds(socketTimeout))
                .responseTimeout(Timeout.ofSeconds(responseTimeout))
                .connectionKeepAlive(TimeValue.ofSeconds(connectionKeepAlive))
                .validateAfterInactivity(TimeValue.ofSeconds(validateAfterInactivity))
                .connectionTimeToLive(TimeValue.ofSeconds(connectionTimeToLive))
                .idleTimeout(Timeout.ofSeconds(idleTimeout));
    }
}
