package eu.domibus.core.plugin.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.functions.AuthenticatedProcedure;
import eu.domibus.common.DeliverMessageEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.notification.AsyncNotificationConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jms.config.JmsListenerContainerFactory;

import jakarta.jms.JMSException;
import jakarta.jms.Message;
import java.util.HashMap;

import static org.mockito.Mockito.*;

/**
 * @author Arun Venugopal
 * @author Federico Martini
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PluginAsyncNotificationListenerTest {

    @InjectMocks
    PluginAsyncNotificationListener pluginAsyncNotificationListener;

    @Mock
    ObjectMapper objectMapper;

    @Mock
    protected JmsListenerContainerFactory internalJmsListenerContainerFactory;

    @Mock
    protected AuthUtils authUtils;

    @Mock
    JmsUtil jmsUtil;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected AsyncNotificationConfiguration notificationListenerService;

    @Mock
    protected PluginEventNotifierProvider pluginEventNotifierProvider;


    @Test
    public void onMessage(@Mock Message message,
            @Mock PluginEventNotifier pluginEventNotifier,
            @Mock DeliverMessageEvent deliverMessageEvent) throws Exception {
        String messageId = "123";
        NotificationType notificationType = NotificationType.MESSAGE_FRAGMENT_RECEIVED;
        when(message.getStringProperty(MessageConstants.MESSAGE_ID)).thenReturn(messageId);
        when(message.getStringProperty(MessageConstants.NOTIFICATION_TYPE)).thenReturn(notificationType.toString());
        when(message.getStringProperty(AsyncNotificationConfiguration.BODY)).thenReturn("{}");
        when(message.getStringProperty(AsyncNotificationConfiguration.EVENT_CLASS)).thenReturn(DeliverMessageEvent.class.getName());
        when(pluginEventNotifierProvider.getPluginEventNotifier(notificationType)).thenReturn(pluginEventNotifier);
        // the body is deserialised into the event instance the notifier receives
        when(objectMapper.readValue("{}", DeliverMessageEvent.class)).thenReturn(deliverMessageEvent);
        PluginAsyncNotificationListener spyListener = spy(pluginAsyncNotificationListener);
        doReturn(new HashMap<>()).when(spyListener).getMessageProperties(message);

        spyListener.doOnMessage(message);

        BackendConnector<?, ?> backendConnector = notificationListenerService.getBackendConnector();
        verify(pluginEventNotifier).notifyPlugin(any(DeliverMessageEvent.class), eq(backendConnector));
    }

    @Test
    public void onMessage_addsAuthentication(@Mock Message message,
            @Mock PluginEventNotifier pluginEventNotifier) {

        // When
        pluginAsyncNotificationListener.onMessage(message);

        ArgumentCaptor<AuthenticatedProcedure> functionCaptor = ArgumentCaptor.forClass(AuthenticatedProcedure.class);
        ArgumentCaptor<String> usernameCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<AuthRole> roleCaptor = ArgumentCaptor.forClass(AuthRole.class);
        verify(authUtils).runWithSecurityContext(functionCaptor.capture(),
                usernameCaptor.capture(), passwordCaptor.capture(), roleCaptor.capture());
        Assertions.assertNotNull(functionCaptor.getValue());
        Assertions.assertEquals("notif", usernameCaptor.getValue());
        Assertions.assertEquals("notif", passwordCaptor.getValue());
        Assertions.assertEquals(AuthRole.ROLE_ADMIN, roleCaptor.getValue());
    }
}
