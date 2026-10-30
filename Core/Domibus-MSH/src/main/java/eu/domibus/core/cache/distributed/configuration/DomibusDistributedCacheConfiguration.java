package eu.domibus.core.cache.distributed.configuration;

import com.hazelcast.config.*;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.spring.cache.HazelcastCacheManager;
import eu.domibus.api.cluster.ClusterDeploymentCondition;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.server.ServerInfoService;
import eu.domibus.common.DomibusCacheConstants;
import eu.domibus.core.cache.distributed.DistributedCacheDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.environment.DomibusEnvironmentUtil;
import org.apache.commons.lang3.BooleanUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.cache.distributed.configuration.HazelcastServerNameValidator.NODE_NAME_ATTRIBUTE;


/**
 * @author Cosmin Baciu
 * @since 5.1
 */
@Conditional(ClusterDeploymentCondition.class)
@Configuration
public class DomibusDistributedCacheConfiguration {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusDistributedCacheConfiguration.class);

    public static final String DOMIBUS_CLUSTER = "domibusDistributedCacheCluster";

    protected DomibusPropertyProvider domibusPropertyProvider;

    protected DomibusDistributedCacheConfigurationHelper distributedCacheConfigurationHelper;

    private HazelcastServerNameValidator hazelcastServerNameValidator;

    public DomibusDistributedCacheConfiguration(DomibusPropertyProvider domibusPropertyProvider, DomibusDistributedCacheConfigurationHelper distributedCacheConfigurationHelper, HazelcastServerNameValidator hazelcastServerNameValidator) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.distributedCacheConfigurationHelper = distributedCacheConfigurationHelper;
        this.hazelcastServerNameValidator = hazelcastServerNameValidator;
    }

    @Bean(name = DomibusCacheConstants.DISTRIBUTED_CACHE_MANAGER)
    public org.springframework.cache.CacheManager distributedCacheManager(HazelcastInstance instance) {
        LOG.info("Creating the distributed cache bean");

        final HazelcastCacheManager hazelcastCacheManager = new HazelcastCacheManager(instance);

        LOG.info("Finished creating the distributed cache bean");
        return hazelcastCacheManager;
    }

    @Bean
    public DistributedCacheDao distributedCacheService(HazelcastInstance hazelcastInstance,
                                                       DomibusPropertyProvider domibusPropertyProvider,
                                                       DomibusDistributedCacheConfigurationHelper distributedCacheConfigurationHelper) {
        return new DistributedCacheDao(hazelcastInstance, domibusPropertyProvider, distributedCacheConfigurationHelper);
    }

    @Bean(destroyMethod = "shutdown")
    public HazelcastInstance hazelcastInstance(Environment environment, ServerInfoService serverInfoService) {
        Config config = new Config();
        config.setClusterName(DOMIBUS_CLUSTER);
        config.setProperty("hazelcast.logging.type", "slf4j");
        if (DomibusEnvironmentUtil.INSTANCE.isTomcat(environment)) {
            // Spring must keep Hazelcast available until Tomcat's graceful drain has finished.
            config.setProperty("hazelcast.shutdownhook.enabled", "false");
            LOG.debug("Disabled the Hazelcast JVM shutdown hook; Spring will shut down the distributed cache");
        }

        NetworkConfig networkConfig = new NetworkConfig();
        final Integer hazelcastPort = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT);
        final boolean portAutoincrement = BooleanUtils.toBoolean(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT_AUTOINCREMENT));
        final Integer portAutoincrementCount = domibusPropertyProvider.getIntegerProperty(DOMIBUS_DISTRIBUTED_CACHE_PORT_COUNT);

        LOG.info("Using distributed cache port [{}], port autoincrement [{}], port autoincrement count [{}]", hazelcastPort, portAutoincrement, portAutoincrementCount);
        networkConfig.setPort(hazelcastPort).setPortAutoIncrement(portAutoincrement).setPortCount(portAutoincrementCount);
        config.setNetworkConfig(networkConfig);

        //join config
        JoinConfig joinConfig = new JoinConfig();
        networkConfig.setJoin(joinConfig);
        MulticastConfig multicastConfig = new MulticastConfig();
        multicastConfig.setEnabled(false);
        joinConfig.setMulticastConfig(multicastConfig);

        //set cluster members
        TcpIpConfig tcpIpConfig = new TcpIpConfig();
        joinConfig.setTcpIpConfig(tcpIpConfig);
        tcpIpConfig.setEnabled(true);
        final ArrayList<String> members = new ArrayList<>();
        List<String> clusterMembers = domibusPropertyProvider.getCommaSeparatedPropertyValues(DOMIBUS_DISTRIBUTED_CACHE_MEMBERS);
        LOG.info("Distributed cache cluster members are [{}]", clusterMembers);
        members.addAll(clusterMembers);
        tcpIpConfig.setMembers(members);

        final String serverName = Objects.toString(serverInfoService.getServerName(), "");
        config.getMemberAttributeConfig().setAttribute(NODE_NAME_ATTRIBUTE, serverName);

        HazelcastInstance instance = Hazelcast.newHazelcastInstance(config);
        LOG.info("Started distributed cache");
        validateUniqueServerName(instance, serverName);
        instance.getCluster().addMembershipListener(new HazelcastClusterMembershipListener());
        instance.addDistributedObjectListener(new HazelcastDistributedObjectListener());

        return instance;
    }

    protected void validateUniqueServerName(HazelcastInstance instance, String serverName) {
        try {
            hazelcastServerNameValidator.validateUniqueServerName(instance, serverName);
        } catch (DomibusCoreException e) {
            LOG.error("Shutting down the distributed cache: the server name is not unique in the cluster");
            instance.shutdown();
            throw e;
        }
    }
}
