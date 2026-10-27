package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.core.ssl.offload.SslOffloadService;
import org.apache.hc.client5.http.HttpRoute;
import org.apache.hc.client5.http.impl.routing.DefaultRoutePlanner;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.net.InetAddress;
import java.net.URL;

import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.when;

/**
 * @author Sebastian-Ion TINCU
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusHttpRoutePlannerTest {

    @Mock
    private HttpRoute route;

    @Mock
    private HttpHost host;

    @Mock
    private HttpRequest request;

    @Mock
    private HttpContext context;

    @Mock
    private SslOffloadService sslOffloadService;

    @InjectMocks
    private DomibusHttpRoutePlanner domibusHttpRoutePlanner;

    @BeforeEach
    public void stubDelegateRoutePlanner() throws Exception {
        // DomibusHttpRoutePlanner delegates to its own DefaultRoutePlanner field, which it builds in
        // the constructor; replace it so the delegated route is the one under assertion.
        DefaultRoutePlanner delegate = mock(DefaultRoutePlanner.class);
        lenient().when(delegate.determineRoute(nullable(HttpHost.class), nullable(HttpContext.class))).thenReturn(route);
        // a target host is required whenever the offloaded route is rebuilt
        lenient().when(route.getTargetHost()).thenReturn(host);
        ReflectionTestUtils.setField(domibusHttpRoutePlanner, "routePlanner", delegate);
    }

    @Test
    public void testDetermineRoute_sslOffloadDisabled() throws Exception {
        // GIVEN
        final String unsecuredTargetUri = "http://ec.europa.eu";
        when(host.toURI()).thenReturn(unsecuredTargetUri);
        when(sslOffloadService.isSslOffloadEnabled(new URL(unsecuredTargetUri))).thenReturn(Boolean.FALSE);

        // WHEN
        HttpRoute result = domibusHttpRoutePlanner.determineRoute(host, context);

        // THEN
        Assertions.assertSame(route, result, "Should have not replaced the initial route when SSL offloading is disabled");
    }


    @Test
    public void testDetermineRoute_sslOffloadDisabledForMalformedUrl() throws Exception {

        when(host.toURI()).thenReturn(null);

        when(sslOffloadService.isSslOffloadEnabled(null)).thenReturn(Boolean.FALSE);

        // WHEN
        HttpRoute result = domibusHttpRoutePlanner.determineRoute(host, context);

        // THEN
        Assertions.assertSame(route, result, "Should have not replaced the initial route when SSL offloading is disabled because the target URI is malformed");
    }


    @Test
    public void testDetermineRoute_sslOffloadEnabled() throws Exception {
        // GIVEN
        final String unsecuredTargetUri = "https://ec.europa.eu";
        when(host.toURI()).thenReturn(unsecuredTargetUri);
        when(sslOffloadService.isSslOffloadEnabled(new URL(unsecuredTargetUri))).thenReturn(Boolean.TRUE);

        // WHEN
        HttpRoute result = domibusHttpRoutePlanner.determineRoute(host, context);

        // THEN
        Assertions.assertNotSame(route, result, "Should have replaced the initial route when SSL offloading is enabled");
    }

    @Test
    public void testDetermineRoute_sslOffloadEnabled_routeWithoutProxy(@Mock HttpHost initialTargetHost,
            @Mock InetAddress initialLocalAddress) throws Exception {
        // GIVEN
        final String unsecuredTargetUri = "https://ec.europa.eu";
        when(host.toURI()).thenReturn(unsecuredTargetUri);
        when(sslOffloadService.isSslOffloadEnabled(new URL(unsecuredTargetUri))).thenReturn(Boolean.TRUE);
        when(route.getProxyHost()).thenReturn(null);
        when(route.getTargetHost()).thenReturn(initialTargetHost);
        when(route.getLocalAddress()).thenReturn(initialLocalAddress);

        // WHEN
        domibusHttpRoutePlanner.determineRoute(host, context);
        new HttpRoute(initialTargetHost, initialLocalAddress, false);
    }


    @Test
    public void testDetermineRoute_sslOffloadEnabled_routeWithProxy(@Mock HttpHost initialTargetHost,
            @Mock InetAddress initialLocalAddress,
            @Mock HttpHost initialProxyHost) throws Exception {
        // GIVEN
        final String unsecuredTargetUri = "https://ec.europa.eu";
        when(host.toURI()).thenReturn(unsecuredTargetUri);
        when(sslOffloadService.isSslOffloadEnabled(new URL(unsecuredTargetUri))).thenReturn(Boolean.TRUE);
        when(route.getProxyHost()).thenReturn(initialProxyHost);
        when(route.getTargetHost()).thenReturn(initialTargetHost);
        when(route.getLocalAddress()).thenReturn(initialLocalAddress);

        // WHEN
        domibusHttpRoutePlanner.determineRoute(host, context);
        new HttpRoute(initialTargetHost, initialLocalAddress, initialProxyHost, false);
    }
}
