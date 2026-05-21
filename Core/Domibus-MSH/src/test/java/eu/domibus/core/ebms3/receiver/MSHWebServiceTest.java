package eu.domibus.core.ebms3.receiver;

import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.message.SignalMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.handler.IncomingMessageHandler;
import eu.domibus.core.ebms3.receiver.handler.IncomingMessageHandlerFactory;
import eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider;
import eu.domibus.core.util.MessageUtil;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.WebServiceContext;
import jakarta.xml.ws.WebServiceException;
import jakarta.xml.ws.handler.MessageContext;

import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * @author Arun Raj
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MSHWebServiceTest {

    @InjectMocks
    MSHWebservice mshWebservice;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    WebServiceContext webServiceContext;

    @Mock
    MessageUtil messageUtil;

    @Mock
    IncomingMessageHandlerFactory incomingMessageHandlerFactory;

    @Mock
    SignalMessageSoapEnvelopeSpiDelegate signalMessageSoapEnvelopeSpiDelegate;

    @Mock
    DomainContextProvider domainContextProvider;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testInvokeHappyFlow(@Mock SOAPMessage request,
            @Mock Ebms3MessagingWithSecurityProfileMetadata messaging,
            @Mock IncomingMessageHandler messageHandler) throws EbMS3Exception {
        try (MockedStatic mockStaticPhaseInterceptorChain = mockStatic(PhaseInterceptorChain.class)) {
//            mockStaticPhaseInterceptorChain.when(() -> PhaseInterceptorChain.getCurrentMessage()).thenAnswer(invocation -> message);
            mockStaticPhaseInterceptorChain.when(() -> PhaseInterceptorChain.setCurrentMessage(nullable(org.apache.cxf.phase.PhaseInterceptorChain.class), nullable(org.apache.cxf.message.Message.class))).thenCallRealMethod();
            MessageImpl message = getMessage(messaging);
            when(incomingMessageHandlerFactory.getMessageHandler(request, messaging.getEbms3Messaging())).thenReturn(messageHandler);
            when(webServiceContext.getMessageContext()).thenReturn(Mockito.mock(MessageContext.class));

            mshWebservice.invoke(request);
            verify(messageHandler).processMessage(request, messaging);
        }
    }

    public static MessageImpl getMessage(Ebms3MessagingWithSecurityProfileMetadata messaging) {
        MessageImpl message1 = new MessageImpl();
        ExchangeImpl e = new ExchangeImpl();
        message1.setExchange(e);
        message1.put(DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA, messaging);
        e.put(DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA, messaging);
        return message1;
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testInvokeNoHandlerFound(@Mock SOAPMessage request,
            @Mock Ebms3MessagingWithSecurityProfileMetadata messaging,
            @Mock IncomingMessageHandler messageHandler) throws EbMS3Exception {
        try (MockedStatic mockStaticPhaseInterceptorChain = mockStatic(PhaseInterceptorChain.class)) {
//            mockStaticPhaseInterceptorChain.when(() -> PhaseInterceptorChain.getCurrentMessage()).thenAnswer(invocation -> message);
            mockStaticPhaseInterceptorChain.when(() -> PhaseInterceptorChain.setCurrentMessage(nullable(org.apache.cxf.phase.PhaseInterceptorChain.class), nullable(org.apache.cxf.message.Message.class))).thenCallRealMethod();
            MessageImpl message = getMessage(messaging);
            when(incomingMessageHandlerFactory.getMessageHandler(request, messaging.getEbms3Messaging())).thenReturn(null);

            Assertions.assertThrows(WebServiceException.class, () -> mshWebservice.invoke(request));
            verify(messageHandler, never()).processMessage(request, messaging);
        }
    }
}
