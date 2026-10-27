package eu.domibus.plugin.ws.property.listeners;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mockito;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import jakarta.xml.ws.Endpoint;
import java.util.HashMap;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
public class MtomEnabledChangeListenerTest {


    @Mock
    private Endpoint backendInterfaceEndpoint;

    @Mock
    private Endpoint backendInterfaceEndpointDeprecated;

    private MtomEnabledChangeListener listener;

    @BeforeEach
    public void setUp() {
        listener = new MtomEnabledChangeListener(backendInterfaceEndpoint, backendInterfaceEndpointDeprecated);
    }

    @Test
    public void handlesProperty_false() {
        boolean result = listener.handlesProperty("wsplugin.schema.validation.enabled");
        Assertions.assertFalse(result);
    }

    @Test
    public void handlesProperty_true() {
        boolean result = listener.handlesProperty("wsplugin.mtom.enabled");
        Assertions.assertTrue(result);
    }

    @Test
    public void propertyValueChanged() {
        HashMap<String, Object> prop = new HashMap<>();
        HashMap<String, Object> propDeprecated = new HashMap<>();
        Mockito.when(backendInterfaceEndpoint.getProperties()).thenReturn(prop);
        Mockito.when(backendInterfaceEndpointDeprecated.getProperties()).thenReturn(propDeprecated);

        listener.propertyValueChanged("default", "wsplugin.mtom.enabled", "true");

        Assertions.assertEquals("true", prop.get("mtom-enabled"));
        Assertions.assertEquals("true", propDeprecated.get("mtom-enabled"));
    }
}
