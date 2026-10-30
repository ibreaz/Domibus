package eu.domibus.core.cache.distributed.configuration;

import com.hazelcast.cluster.Cluster;
import com.hazelcast.cluster.Member;
import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.server.ServerInfoService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static eu.domibus.api.property.DomibusConfigurationService.CLUSTER_DEPLOYMENT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.cache.distributed.configuration.HazelcastServerNameValidator.NODE_NAME_ATTRIBUTE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * @author maierga
 * @since 5.2.2
 */
class DomibusDistributedCacheConfigurationTest {

    @Test
    void setsServerNameAsHazelcastMemberAttribute() {
        // given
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
                .withProperty(CLUSTER_DEPLOYMENT, "true");
        try (MockedStatic<Hazelcast> hazelcast = mockStatic(Hazelcast.class);
             AnnotationConfigApplicationContext applicationContext = new AnnotationConfigApplicationContext()) {
            hazelcast.when(() -> Hazelcast.newHazelcastInstance(any(Config.class))).thenReturn(hazelcastInstance);
            applicationContext.setEnvironment(mockEnvironment);
            applicationContext.registerBean(DomibusPropertyProvider.class, () -> domibusPropertyProvider);
            applicationContext.registerBean(DomibusDistributedCacheConfigurationHelper.class, () -> domibusDistributedCacheConfigurationHelper);
            applicationContext.registerBean(ServerInfoService.class, () -> serverInfoService("localhost01"));
            applicationContext.registerBean(HazelcastServerNameValidator.class);
            applicationContext.register(DomibusDistributedCacheConfiguration.class);

            // when
            applicationContext.refresh();

            // then
            ArgumentCaptor<Config> configArgumentCaptor = ArgumentCaptor.forClass(Config.class);
            hazelcast.verify(() -> Hazelcast.newHazelcastInstance(configArgumentCaptor.capture()));
            Config config = configArgumentCaptor.getValue();
            assertEquals("localhost01", config.getMemberAttributeConfig().getAttributes().get(NODE_NAME_ATTRIBUTE));
            assertSame(hazelcastInstance, applicationContext.getBean(HazelcastInstance.class));
            verify(hazelcastInstance, never()).shutdown();
        }
    }

    @Test
    void failsAndShutsDownHazelcastWhenAnotherMemberHasTheSameServerName() {
        // given
        DomibusPropertyProvider domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        HazelcastInstance hazelcastInstance = mock(HazelcastInstance.class);
        Cluster cluster = mock(Cluster.class);
        when(hazelcastInstance.getCluster()).thenReturn(cluster);
        Member localMember = mock(Member.class);
        when(localMember.localMember()).thenReturn(true);
        Member otherMember = mock(Member.class);
        when(otherMember.getAttribute(NODE_NAME_ATTRIBUTE)).thenReturn("localhost");
        when(cluster.getMembers()).thenReturn(Set.of(localMember, otherMember));
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT)).thenReturn(5701);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT_COUNT)).thenReturn(1);
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_DISTRIBUTED_CACHE_MEMBERS)).thenReturn(Collections.singletonList("127.0.0.1"));

        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty(CLUSTER_DEPLOYMENT, "true");
        try (MockedStatic<Hazelcast> hazelcast = mockStatic(Hazelcast.class);
             AnnotationConfigApplicationContext applicationContext = new AnnotationConfigApplicationContext()) {
            hazelcast.when(() -> Hazelcast.newHazelcastInstance(any(Config.class))).thenReturn(hazelcastInstance);
            applicationContext.setEnvironment(mockEnvironment);
            applicationContext.registerBean(DomibusPropertyProvider.class, () -> domibusPropertyProvider);
            applicationContext.registerBean(DomibusDistributedCacheConfigurationHelper.class, () -> mock(DomibusDistributedCacheConfigurationHelper.class));
            applicationContext.registerBean(ServerInfoService.class, () -> serverInfoService("localhost"));
            applicationContext.registerBean(HazelcastServerNameValidator.class);
            applicationContext.register(DomibusDistributedCacheConfiguration.class);

            // when
            BeanCreationException exception = assertThrows(BeanCreationException.class, applicationContext::refresh);

            // then
            assertInstanceOf(DomibusCoreException.class, exception.getMostSpecificCause());
            verify(hazelcastInstance).shutdown();
        }
    }

    private ServerInfoService serverInfoService(String serverName) {
        ServerInfoService serverInfoService = mock(ServerInfoService.class);
        when(serverInfoService.getServerName()).thenReturn(serverName);
        return serverInfoService;
    }
}
