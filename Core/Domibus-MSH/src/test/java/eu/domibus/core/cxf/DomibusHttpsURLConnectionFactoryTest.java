package eu.domibus.core.cxf;

import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.cxf.configuration.jsse.TLSClientParameters;
import org.apache.cxf.transport.https.HttpsURLConnectionFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_CONNECTION_CXF_SSL_OFFLOAD_ENABLE;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusHttpsURLConnectionFactoryTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private TLSClientParameters tlsClientParameters;

    @Mock
    private Proxy proxy;

    @Mock
    private URL url;

    @Mock
    private HttpURLConnection httpURLConnection;

    @InjectMocks
    private DomibusHttpsURLConnectionFactory domibusHttpsURLConnectionFactory;

    @Test
    @Disabled("EDELIVERY-16641")
    public void createConnection() throws Exception {
        HttpsURLConnectionFactory mockHttpsURLConnectionFactory = mock(HttpsURLConnectionFactory.class, CALLS_REAL_METHODS);
        doAnswer(invocation -> httpURLConnection).when(mockHttpsURLConnectionFactory).createConnection(nullable(org.apache.cxf.configuration.jsse.TLSClientParameters.class), nullable(Proxy.class), nullable(URL.class));
        try (MockedConstruction mockConsHttpsURLConnectionFactory = mockConstructionWithAnswer(HttpsURLConnectionFactory.class, delegatesTo(mockHttpsURLConnectionFactory))) {
            when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_CONNECTION_CXF_SSL_OFFLOAD_ENABLE)).thenReturn(Boolean.FALSE);

            HttpURLConnection connection = domibusHttpsURLConnectionFactory.createConnection(tlsClientParameters, proxy, url);
            Assertions.assertSame(httpURLConnection, connection, "Should have returned the correct HTTP URL connection");
            verify(url, never()).openConnection(proxy);
        }
    }

    @Test
    public void createConnection_sslOffloading() throws Exception {
        HttpsURLConnectionFactory mockHttpsURLConnectionFactory = mock(HttpsURLConnectionFactory.class, CALLS_REAL_METHODS);
        doAnswer(invocation -> {
            Assertions.fail("Should have not called the super create connection when SSL offloading");
            return null;
        }).when(mockHttpsURLConnectionFactory).createConnection(nullable(org.apache.cxf.configuration.jsse.TLSClientParameters.class), nullable(Proxy.class), nullable(URL.class));
        try (MockedConstruction mockConsHttpsURLConnectionFactory = mockConstructionWithAnswer(HttpsURLConnectionFactory.class, delegatesTo(mockHttpsURLConnectionFactory))) {
            when(url.openConnection(proxy)).thenReturn(httpURLConnection);
            when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_CONNECTION_CXF_SSL_OFFLOAD_ENABLE)).thenReturn(Boolean.TRUE);

            HttpURLConnection connection = domibusHttpsURLConnectionFactory.createConnection(tlsClientParameters, proxy, url);

            Assertions.assertSame(httpURLConnection, connection, "Should have returned the correct HTTP URL connection");
        }
    }
}
