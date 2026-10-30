package eu.domibus.core.cache.distributed.configuration;

import com.hazelcast.cluster.Cluster;
import com.hazelcast.cluster.Member;
import com.hazelcast.core.HazelcastInstance;
import eu.domibus.api.exceptions.DomibusCoreException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static eu.domibus.core.cache.distributed.configuration.HazelcastServerNameValidator.NODE_NAME_ATTRIBUTE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author maierga
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
class HazelcastServerNameValidatorTest {

    @Mock
    HazelcastInstance hazelcastInstance;

    @Mock
    Cluster cluster;

    HazelcastServerNameValidator validator = new HazelcastServerNameValidator();

    @BeforeEach
    void setUp() {
        when(hazelcastInstance.getCluster()).thenReturn(cluster);
    }

    @Test
    void validateUniqueServerNameFailsWhenAnotherMemberHasTheSameServerName() {
        // given
        Member localMember = member(true, "localhost");
        Member otherMember = member(false, "localhost");
        when(cluster.getMembers()).thenReturn(Set.of(localMember, otherMember));

        // when
        DomibusCoreException exception = assertThrows(DomibusCoreException.class, () -> validator.validateUniqueServerName(hazelcastInstance, "localhost"));

        // then
        assertTrue(exception.getMessage().contains("Server name [localhost] is already used"));
    }

    @Test
    void validateUniqueServerNamePassesWhenOtherMembersHaveDifferentServerNames() {
        // given
        Member localMember = member(true, "localhost01");
        Member otherMember = member(false, "localhost02");
        when(cluster.getMembers()).thenReturn(Set.of(localMember, otherMember));

        // when
        validator.validateUniqueServerName(hazelcastInstance, "localhost01");

        // then
        verify(otherMember).getAttribute(NODE_NAME_ATTRIBUTE);
    }

    @Test
    void validateUniqueServerNamePassesWhenOnlyTheLocalMemberIsInTheCluster() {
        // given
        Member localMember = member(true, "localhost01");
        when(cluster.getMembers()).thenReturn(Set.of(localMember));

        // when
        validator.validateUniqueServerName(hazelcastInstance, "localhost01");

        // then
        verify(localMember, never()).getAttribute(NODE_NAME_ATTRIBUTE);
    }

    @Test
    void validateUniqueServerNamePassesWhenOtherMemberHasNoServerNameAttribute() {
        // given
        Member localMember = member(true, "");
        Member otherMember = member(false, null);
        when(cluster.getMembers()).thenReturn(Set.of(localMember, otherMember));

        // when
        validator.validateUniqueServerName(hazelcastInstance, "");

        // then
        verify(otherMember).getAttribute(NODE_NAME_ATTRIBUTE);
    }

    private Member member(boolean local, String serverName) {
        Member member = mock(Member.class);
        when(member.localMember()).thenReturn(local);
        if (!local) {
            when(member.getAttribute(NODE_NAME_ATTRIBUTE)).thenReturn(serverName);
        }
        return member;
    }
}
