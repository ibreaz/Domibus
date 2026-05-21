package eu.domibus.core.cxf;

import eu.domibus.core.ssl.offload.SslOffloadService;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.apache.cxf.service.model.EndpointInfo;
import org.apache.cxf.transport.http.Address;
import org.apache.cxf.transport.http.URLConnectionHTTPConduit;
import org.apache.cxf.transports.http.configuration.HTTPClientPolicy;
import org.apache.cxf.ws.addressing.EndpointReferenceType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusURLConnectionHTTPConduitTest {

    private Message message = new MessageImpl();

    @Mock
    private HTTPClientPolicy csPolicy;

    @Mock
    private DomibusHttpsURLConnectionFactory domibusHttpsURLConnectionFactory;

    @Mock
    private SslOffloadService sslOffloadService;

    @Mock
    private DomibusBus bus;

    @Mock
    private EndpointInfo endpointInfo;

    @Mock
    private EndpointReferenceType target;

    @InjectMocks
    private DomibusURLConnectionHTTPConduit domibusURLConnectionHTTPConduit;

    @BeforeEach
    public void stubSuperCallToSetupConnection() {
        URLConnectionHTTPConduit mockURLConnectionHTTPConduit = mock(URLConnectionHTTPConduit.class, CALLS_REAL_METHODS);
//        doAnswer(invocation -> null).when(mockURLConnectionHTTPConduit).setupConnection(nullable(org.apache.cxf.message.Message.class), nullable(org.apache.cxf.transport.http.Address.class), nullable(org.apache.cxf.transports.http.configuration.HTTPClientPolicy.class));
        try (MockedConstruction mockConsURLConnectionHTTPConduit = mockConstructionWithAnswer(URLConnectionHTTPConduit.class, delegatesTo(mockURLConnectionHTTPConduit))) {
        }
    }

    @Test
    public void setupConnection_WithoutSslOffload() throws Exception {
        final Address address = new Address("http://host:8443");
        when(sslOffloadService.isSslOffloadEnabled(address.getURL())).thenReturn(false);

        domibusURLConnectionHTTPConduit.setupConnection(message, address, csPolicy);
        verify(sslOffloadService, never()).offload(address);
    }

    @Test
    public void setupConnection_WithSslOffload() throws Exception {
        final Address address = new Address("https://host:8443");
        when(sslOffloadService.isSslOffloadEnabled(address.getURL())).thenReturn(true);

        domibusURLConnectionHTTPConduit.setupConnection(message, address, csPolicy);
        verify(sslOffloadService).offload(address);
    }
}
