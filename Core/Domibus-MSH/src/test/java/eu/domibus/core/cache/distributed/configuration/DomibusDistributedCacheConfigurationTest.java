package eu.domibus.core.cache.distributed.configuration;

import com.hazelcast.cluster.Cluster;
import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.util.Collections;
import java.util.List;

import static eu.domibus.api.property.DomibusConfigurationService.CLUSTER_DEPLOYMENT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.plugin.environment.DomibusEnvironmentConstants.DOMIBUS_ENVIRONMENT_SERVER_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusDistributedCacheConfigurationTest {

    @ParameterizedTest
    @CsvSource({"tomcat,false", "weblogic,", "wildfly,"})
    void disablesJvmShutdownHookOnlyOnTomcatAndRetainsSpringShutdown(String serverName, String expectedShutdownHookProperty) {
        DomibusPropertyProvider domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        DomibusDistributedCacheConfigurationHelper domibusDistributedCacheConfigurationHelper = mock(DomibusDistributedCacheConfigurationHelper.class);
        HazelcastInstance hazelcastInstance = mock(HazelcastInstance.class);
        Cluster cluster = mock(Cluster.class);
        when(hazelcastInstance.getCluster()).thenReturn(cluster);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT)).thenReturn(5701);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT_AUTOINCREMENT)).thenReturn(false);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT_COUNT)).thenReturn(1);
        List<String> clusterMembers = Collections.singletonList("127.0.0.1");
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_DISTRIBUTED_CACHE_MEMBERS)).thenReturn(clusterMembers);

        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty(DOMIBUS_ENVIRONMENT_SERVER_NAME, serverName)
                .withProperty(CLUSTER_DEPLOYMENT, "true");
        try (MockedStatic<Hazelcast> hazelcast = mockStatic(Hazelcast.class);
             AnnotationConfigApplicationContext applicationContext = new AnnotationConfigApplicationContext()) {
            hazelcast.when(() -> Hazelcast.newHazelcastInstance(any(Config.class))).thenReturn(hazelcastInstance);
            applicationContext.setEnvironment(mockEnvironment);
            applicationContext.registerBean(DomibusPropertyProvider.class, () -> domibusPropertyProvider);
            applicationContext.registerBean(DomibusDistributedCacheConfigurationHelper.class, () -> domibusDistributedCacheConfigurationHelper);
            applicationContext.register(DomibusDistributedCacheConfiguration.class);

            applicationContext.refresh();

            ArgumentCaptor<Config> configArgumentCaptor = ArgumentCaptor.forClass(Config.class);
            hazelcast.verify(() -> Hazelcast.newHazelcastInstance(configArgumentCaptor.capture()));
            Config config = configArgumentCaptor.getValue();
            assertEquals(expectedShutdownHookProperty, config.getProperties().getProperty("hazelcast.shutdownhook.enabled"));
            HazelcastInstance managedHazelcastInstance = applicationContext.getBean(HazelcastInstance.class);
            assertSame(hazelcastInstance, managedHazelcastInstance);
            verify(hazelcastInstance, never()).shutdown();
        }

        verify(hazelcastInstance).shutdown();
    }
}
