package eu.domibus.tomcat.activemq.condition;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.convert.ConversionFailedException;
import org.springframework.mock.env.MockEnvironment;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class EmbeddedActiveMQBrokerConditionTest {

    @Test
    void explicitSwitchOverridesXmlPresence() {
        assertFalse(matches(new MockEnvironment().withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "false")
                .withProperty(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE, "file:/activemq.xml")));
        assertTrue(matches(new MockEnvironment().withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "true")));
    }

    @Test
    void omittedSwitchPreservesLegacyModeSelection() {
        assertTrue(matches(new MockEnvironment().withProperty(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE, "file:/activemq.xml")));
        assertFalse(matches(new MockEnvironment()));
        assertFalse(matches(new MockEnvironment().withProperty(ACTIVE_MQ_EMBEDDED_CONFIGURATION_FILE, " ")));
    }

    @Test
    void malformedSwitchFailsRatherThanSilentlyDisablingBroker() {
        assertThrows(ConversionFailedException.class,
                () -> matches(new MockEnvironment().withProperty(ACTIVE_MQ_EMBEDDED_ENABLED, "invalid")));
    }

    private boolean matches(MockEnvironment environment) {
        ConditionContext context = mock(ConditionContext.class);
        when(context.getEnvironment()).thenReturn(environment);
        boolean embedded = new EmbeddedActiveMQCondition().matches(context, null);
        assertEquals(!embedded, new DummyEmbeddedActiveMQCondition().matches(context, null));
        return embedded;
    }
}
