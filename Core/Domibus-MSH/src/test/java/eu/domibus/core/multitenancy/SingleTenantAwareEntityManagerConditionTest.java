package eu.domibus.core.multitenancy;

import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.core.jpa.SingleTenantAwareEntityManagerCondition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * @author Sebastian-Ion TINCU
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SingleTenantAwareEntityManagerConditionTest {

    @InjectMocks
    private SingleTenantAwareEntityManagerCondition singleTenantAwareEntityManagerCondition;

    @Mock
    private ConditionContext context;

    @Mock
    private Environment environment;

    @Test
    public void testMatches_falseWhenNoEnvironment() {

        when(context.getEnvironment()).thenReturn(null);

        boolean matches = singleTenantAwareEntityManagerCondition.matches(context, null);

        assertFalse(matches, "Should have not matched when the environment is null");
    }

    @Test
    public void testMatches_trueWhenEnvironmentDoesNotContainTheMultitenancyProperty() {

        when(context.getEnvironment()).thenReturn(environment);

        when(environment.getProperty(DomainService.GENERAL_SCHEMA_PROPERTY)).thenReturn(null);

        boolean matches = singleTenantAwareEntityManagerCondition.matches(context, null);

        assertTrue(matches, "Should have matched when the environment doesn't contain the multitenancy property");
    }

    @Test
    public void testMatches_trueWhenEnvironmentContainsTheMultitenancyPropertySetToFalse() {

        when(context.getEnvironment()).thenReturn(environment);

        when(environment.getProperty(DomainService.GENERAL_SCHEMA_PROPERTY)).thenReturn("general_schema");

        boolean matches = singleTenantAwareEntityManagerCondition.matches(context, null);

        assertFalse(matches, "Should have not matched when the environment contains the multitenancy property");
    }
}
