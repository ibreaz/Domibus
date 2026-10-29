package eu.domibus.core.cache.distributed.configuration;

import com.hazelcast.cluster.Member;
import com.hazelcast.core.HazelcastInstance;
import eu.domibus.api.cluster.ClusterDeploymentCondition;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * Checks that no other member of the distributed cache cluster uses the same server name.
 * Nodes with the same server name ignore each other's cluster commands (e.g. truststore reload).
 *
 * @author maierga
 * @since 5.2.2
 */
@Conditional(ClusterDeploymentCondition.class)
@Service
public class HazelcastServerNameValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(HazelcastServerNameValidator.class);

    public static final String NODE_NAME_ATTRIBUTE = "domibus.node.name";

    public void validateUniqueServerName(HazelcastInstance hazelcastInstance, String serverName) {
        List<Member> duplicateMembers = getOtherMembersWithServerName(hazelcastInstance, serverName);
        if (duplicateMembers.isEmpty()) {
            LOG.info("Server name [{}] is unique in the distributed cache cluster", serverName);
            return;
        }
        List<String> duplicateAddresses = duplicateMembers.stream().map(member -> String.valueOf(member.getAddress())).toList();
        throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "Server name [" + serverName + "] is already used by the cluster member(s) "
                + duplicateAddresses + ". Each node of the cluster must have a unique server name");
    }

    protected List<Member> getOtherMembersWithServerName(HazelcastInstance hazelcastInstance, String serverName) {
        return hazelcastInstance.getCluster().getMembers().stream()
                .filter(member -> !member.localMember())
                .filter(member -> Objects.equals(serverName, member.getAttribute(NODE_NAME_ATTRIBUTE)))
                .toList();
    }
}
