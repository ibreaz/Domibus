package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.europa.ec.dynamicdiscovery.core.fetcher.impl.AbstractFetcherBuilder;
import eu.europa.ec.dynamicdiscovery.core.fetcher.impl.AbstractURLFetcher;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class DynamicDiscoveryHttpClientConfigurerTest {

    @Test
    void configure() {
        Map<String, Integer> properties = Map.ofEntries(
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_TOTAL, 100),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_MAX_CONNECTIONS_PER_ROUTE, 20),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_REQUEST_TIMEOUT, 30),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECT_TIMEOUT, 31),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_SOCKET_TIMEOUT, 60),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_RESPONSE_TIMEOUT, 61),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_KEEP_ALIVE, 32),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_VALIDATE_AFTER_INACTIVITY, 5),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_CONNECTION_TIME_TO_LIVE, 300),
                entry(DOMIBUS_DYNAMICDISCOVERY_HTTP_CLIENT_IDLE_TIMEOUT, 62));
        DomibusPropertyProvider domibusPropertyProvider = propertyProvider(properties);
        DynamicDiscoveryHttpClientConfigurer configurer =
                new DynamicDiscoveryHttpClientConfigurer(domibusPropertyProvider);
        TestFetcherBuilder builder = new TestFetcherBuilder();

        assertSame(builder, configurer.configure(builder));
        assertEquals(100, builder.getMaxConnectionsTotal());
        assertEquals(20, builder.getMaxConnectionsPerRoute());
        assertEquals(30_000, builder.getConnectionRequestTimeout());
        assertEquals(31_000, builder.getConnectTimeout());
        assertEquals(60_000, builder.getSocketTimeout());
        assertEquals(61_000, builder.getResponseTimeout());
        assertEquals(32_000, builder.getConnectionKeepAlive());
        assertEquals(5_000, builder.getValidateAfterInactivity());
        assertEquals(300_000, builder.getConnectionTimeToLive());
        assertEquals(62_000, builder.getIdleTimeout());
    }

    private DomibusPropertyProvider propertyProvider(Map<String, Integer> properties) {
        return (DomibusPropertyProvider) Proxy.newProxyInstance(
                DomibusPropertyProvider.class.getClassLoader(),
                new Class<?>[]{DomibusPropertyProvider.class},
                (proxy, method, args) -> properties.get(args[0]));
    }

    private static class TestFetcherBuilder extends AbstractFetcherBuilder<TestFetcherBuilder> {

        int getMaxConnectionsTotal() {
            return maxConnectionsTotal;
        }

        int getMaxConnectionsPerRoute() {
            return maxConnectionsPerRoute;
        }

        long getConnectionRequestTimeout() {
            return connectionRequestTimeout.toMilliseconds();
        }

        long getConnectTimeout() {
            return connectTimeout.toMilliseconds();
        }

        long getSocketTimeout() {
            return socketTimeout.toMilliseconds();
        }

        long getResponseTimeout() {
            return responseTimeout.toMilliseconds();
        }

        long getConnectionKeepAlive() {
            return connectionKeepAlive.toMilliseconds();
        }

        long getValidateAfterInactivity() {
            return validateAfterInactivity.toMilliseconds();
        }

        long getConnectionTimeToLive() {
            return connectionTimeToLive.toMilliseconds();
        }

        long getIdleTimeout() {
            return idleTimeout.toMilliseconds();
        }

        @Override
        protected TestFetcherBuilder self() {
            return this;
        }

        @Override
        public AbstractURLFetcher build() {
            return null;
        }
    }
}
