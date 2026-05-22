package eu.domibus.core.plugin;

import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.core.plugin.notification.AsyncNotificationConfigurationService;
import eu.domibus.plugin.AbstractBackendConnector;
import eu.domibus.plugin.BackendConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class BackendConnectorHelperTest {

    @InjectMocks
    BackendConnectorHelper backendConnectorHelper;

    @Mock
    protected BackendConnectorService backendConnectorService;

    @Mock
    protected AsyncNotificationConfigurationService asyncNotificationConfigurationService;


    @Test
    public void isAbstractBackendConnector(@Mock AbstractBackendConnector abstractBackendConnector) {
        assertTrue(backendConnectorHelper.isAbstractBackendConnector(abstractBackendConnector));
    }

    @Test
    public void isAbstractBackendConnector(@Mock BackendConnector backendConnector) {
        assertFalse(backendConnectorHelper.isAbstractBackendConnector(backendConnector));
    }

}
