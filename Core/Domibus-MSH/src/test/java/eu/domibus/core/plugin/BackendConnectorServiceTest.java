package eu.domibus.core.plugin;

import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.plugin.BackendConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class BackendConnectorServiceTest {

    @Mock
    DomainService domainService;

    @Test
    public void getBackendConnector_empty() {
        BackendConnectorProviderImpl backendConnectorProvider = new BackendConnectorProviderImpl(new ArrayList<>(), domainService);

        BackendConnector<?, ?> backendConnector = backendConnectorProvider.getBackendConnector("mybackend");

        assertNull(backendConnector);
    }

    @Test
    public void getBackendConnector(@Mock BackendConnector<?, ?> b1,
            @Mock BackendConnector<?, ?> b2,
            @Mock BackendConnector<?, ?> b3) {
        BackendConnectorProviderImpl backendConnectorProvider = new BackendConnectorProviderImpl(asList(b1, b2, b3), domainService);
        String backendName = "mybackend";
        when(b1.getName()).thenReturn("b1");
        when(b2.getName()).thenReturn("b2");
        when(b3.getName()).thenReturn(backendName);

        BackendConnector<?, ?> backendConnector = backendConnectorProvider.getBackendConnector(backendName);

        assertEquals(b3, backendConnector);
    }

}
