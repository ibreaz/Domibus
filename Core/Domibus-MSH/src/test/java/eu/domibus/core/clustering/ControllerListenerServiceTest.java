package eu.domibus.core.clustering;

import eu.domibus.api.cluster.CommandExecutorService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.jms.JMSException;
import jakarta.jms.Message;

import static org.mockito.Mockito.*;

import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ControllerListenerServiceTest {

    @InjectMocks
    private ControllerListenerService controllerListenerService;

    @Mock
    private CommandExecutorService commandExecutorService;

    @Mock
    private DomainService domainService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Test
    public void testHandleMessageDomainWhenNoDomainWasProvided(@Mock Message message) {
        boolean handled = controllerListenerService.handleMessageDomain(message);
        Assertions.assertTrue(handled);
        verify(domainContextProvider).clearCurrentDomain();
    }

    @Test
    public void testHandleMessageDomainWhenADomainWasProvided(@Mock Message message) throws JMSException {
        String domainCode = "domain1";
        Domain domain = new Domain(domainCode, domainCode);
        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(domainCode);
        when(domainService.getDomain(domainCode)).thenReturn(domain);
        boolean handled = controllerListenerService.handleMessageDomain(message);
        Assertions.assertTrue(handled);
        verify(domainContextProvider).setCurrentDomainWithValidation(domainCode);
    }

    @Test
    public void testHandleMessageDomainWhenInvalidDomainWasProvided(@Mock Message message) throws JMSException {
        String domainCode = "domain1";
        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(domainCode);
        when(domainService.getDomain(domainCode)).thenReturn(null);
        boolean handled = controllerListenerService.handleMessageDomain(message);
        Assertions.assertFalse(handled);
        verify(domainContextProvider, never()).setCurrentDomain(domainCode);
    }

}
