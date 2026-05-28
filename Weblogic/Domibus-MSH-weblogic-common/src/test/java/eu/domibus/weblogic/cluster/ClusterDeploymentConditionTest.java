
package eu.domibus.weblogic.cluster;


import eu.domibus.api.cluster.ClusterDeploymentCondition;
import eu.domibus.api.property.DomibusConfigurationService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Cosmin Baciu
 * @since 4.0.1
 */

@ExtendWith(MockitoExtension.class)
public class ClusterDeploymentConditionTest {

    @InjectMocks
    ClusterDeploymentCondition clusterDeploymentCondition;

    @Mock
    ConditionContext context;

    @Mock
    AnnotatedTypeMetadata metadata;

    @Mock
    Environment environment;

    @Test
    public void testClusterDeploymentFalse() {
        Mockito.when(context.getEnvironment()).thenReturn(environment);
        Mockito.when(environment.getProperty(DomibusConfigurationService.CLUSTER_DEPLOYMENT)).thenReturn("false");

        Assertions.assertFalse(clusterDeploymentCondition.matches(context, metadata));
    }

    @Test
    public void testClusterDeploymentTrue() {
        Mockito.when(context.getEnvironment()).thenReturn(environment);
        Mockito.when(environment.getProperty(DomibusConfigurationService.CLUSTER_DEPLOYMENT)).thenReturn("true");

        assertTrue(clusterDeploymentCondition.matches(context, metadata));
    }
}
