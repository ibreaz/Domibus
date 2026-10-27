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
public class SchemaValidationEnabledChangeListenerTest {


    @Mock
    private Endpoint backendInterfaceEndpoint;

    @Mock
    private Endpoint backendInterfaceEndpointDeprecated;

    private SchemaValidationEnabledChangeListener listener;

    @BeforeEach
    public void setUp()  {
        listener = new SchemaValidationEnabledChangeListener(backendInterfaceEndpoint, backendInterfaceEndpointDeprecated);
    }

    @Test
    public void handlesProperty_true() {
        boolean result = listener.handlesProperty("wsplugin.schema.validation.enabled");
        Assertions.assertTrue(result);
    }

    @Test
    public void handlesProperty_false() {
        boolean result = listener.handlesProperty("wsplugin.mtom.enabled");
        Assertions.assertFalse(result);
    }

    @Test
    public void propertyValueChanged() {
        HashMap<String, Object> propBag = new HashMap<>();
        HashMap<String, Object> propBagDeprecated = new HashMap<>();
        Mockito.when(backendInterfaceEndpoint.getProperties()).thenReturn(propBag);
        Mockito.when(backendInterfaceEndpointDeprecated.getProperties()).thenReturn(propBagDeprecated);

        listener.propertyValueChanged("default", "wsplugin.schema.validation.enabled", "true");

        Assertions.assertEquals("true", propBag.get("schema-validation-enabled"));
        Assertions.assertEquals("true", propBagDeprecated.get("schema-validation-enabled"));
    }
}
