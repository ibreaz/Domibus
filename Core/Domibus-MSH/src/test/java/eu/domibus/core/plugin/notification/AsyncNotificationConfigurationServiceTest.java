package eu.domibus.core.plugin.notification;

import eu.domibus.plugin.notification.AsyncNotificationConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AsyncNotificationConfigurationServiceTest {

    @Test
    public void testGetNotificationListener(@Mock final AsyncNotificationConfiguration notificationListener1,
            @Mock final AsyncNotificationConfiguration notificationListener2) {
        final String backendName = "customPlugin";
        AsyncNotificationConfigurationService asyncNotificationConfigurationService = spy(new AsyncNotificationConfigurationService());
        doReturn(true).when(asyncNotificationConfigurationService).matches(notificationListener1, backendName);

        List<AsyncNotificationConfiguration> notificationListeners = new ArrayList<>();
        notificationListeners.add(notificationListener1);
        notificationListeners.add(notificationListener2);
        asyncNotificationConfigurationService.asyncNotificationConfigurations = notificationListeners;

        AsyncNotificationConfiguration notificationListener = asyncNotificationConfigurationService.getAsyncPluginConfiguration(backendName);
        assertEquals(notificationListener1, notificationListener);

    }

    @Test
    public void testGetNotificationListener_empty() {
        AsyncNotificationConfigurationService asyncNotificationConfigurationService = new AsyncNotificationConfigurationService();
        final String backendName = "customPlugin";

        asyncNotificationConfigurationService.asyncNotificationConfigurations = new ArrayList<>();

        AsyncNotificationConfiguration notificationListener = asyncNotificationConfigurationService.getAsyncPluginConfiguration(backendName);
        assertNull(notificationListener);

    }

}
