package eu.domibus.core.plugin.notification;

import eu.domibus.common.NotificationType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginEventNotifierProviderTest {

    @Test
    public void getPluginEventNotifier(@Mock PluginEventNotifier pluginEventNotifier1,
            @Mock PluginEventNotifier pluginEventNotifier2) {

        NotificationType notificationType = NotificationType.MESSAGE_RECEIVED;
        List<PluginEventNotifier> list = new ArrayList<>();
        list.add(pluginEventNotifier1);
        list.add(pluginEventNotifier2);

        PluginEventNotifierProvider pluginEventNotifierProvider = new PluginEventNotifierProvider(list);

        when(pluginEventNotifier1.canHandle(notificationType)).thenReturn(false);

        when(pluginEventNotifier2.canHandle(notificationType)).thenReturn(true);

        PluginEventNotifier pluginEventNotifier = pluginEventNotifierProvider.getPluginEventNotifier(notificationType);
        assertEquals(pluginEventNotifier2, pluginEventNotifier);
    }
}
