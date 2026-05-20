package eu.domibus.plugin.jms;

import eu.domibus.ext.services.AuthenticationExtService;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.logging.DomibusLogger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.jms.JMSException;

import static org.mockito.Mockito.*;

import jakarta.jms.MapMessage;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class JMSPluginReceivingListenerTest {

    @Mock
    protected JMSPluginImpl backendJMS;

    @Mock
    protected DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    protected DomainContextExtService domainContextExtService;

    @Mock
    protected AuthenticationExtService authenticationExtService;

    @InjectMocks
    JMSPluginReceivingListener JMSPluginReceivingListener;

    @Test
    @Disabled("EDELIVERY-16641")
    public void receiveMessage(@Mock MapMessage map, @Mock DomibusLogger LOG) {
        when(authenticationExtService.isUnsecureLoginAllowed()).thenReturn(false);
        JMSPluginReceivingListener.receiveMessage(map);
        InOrder inOrder = inOrder(LOG, JMSPluginReceivingListener, backendJMS);
        inOrder.verify(LOG).clearCustomKeys();
        inOrder.verify(JMSPluginReceivingListener).authenticate(map);
        inOrder.verify(backendJMS).receiveMessage(map);

        verify(JMSPluginReceivingListener).authenticate(map);
    }

    @Test
    public void authenticate(@Mock MapMessage map, @Mock DomibusLogger LOG) throws JMSException {
        String username = "cosmin";
        String password = "mypass";
        when(map.getStringProperty(JMSMessageConstants.USERNAME)).thenReturn(username);
        when(map.getStringProperty(JMSMessageConstants.PASSWORD)).thenReturn(password);

        JMSPluginReceivingListener.authenticate(map);
        verify(authenticationExtService).basicAuthenticate(username, password);
        verifyNoMoreInteractions(authenticationExtService);
    }

    @Test
    void authenticateWithMissingUsername(@Mock MapMessage map, @Mock DomibusLogger LOG) throws JMSException {

        when(map.getStringProperty(JMSMessageConstants.USERNAME)).thenReturn(null);

        when(map.getStringProperty(JMSMessageConstants.PASSWORD)).thenReturn("null");

        Assertions.assertThrows(DefaultJmsPluginException.class, () -> JMSPluginReceivingListener.authenticate(map));
        verify(authenticationExtService, never()).basicAuthenticate(anyString(), anyString());
    }

    @Test
    void authenticateWithMissingPassword(@Mock MapMessage map, @Mock DomibusLogger LOG) throws JMSException {
        String username = "cosmin";
        String password = null;
        when(map.getStringProperty(JMSMessageConstants.USERNAME)).thenReturn(username);
        when(map.getStringProperty(JMSMessageConstants.PASSWORD)).thenReturn(password);

        Assertions.assertThrows(DefaultJmsPluginException.class, () -> JMSPluginReceivingListener.authenticate(map));
        verify(authenticationExtService, never()).basicAuthenticate(anyString(), anyString());
    }
}
