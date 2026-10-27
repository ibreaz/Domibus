package eu.domibus.core.proxy;

import eu.domibus.api.proxy.DomibusProxy;
import eu.domibus.api.proxy.DomibusProxyService;
import org.apache.cxf.configuration.security.ProxyAuthorizationPolicy;
import org.apache.cxf.transport.http.HTTPConduit;
import org.apache.cxf.transports.http.configuration.HTTPClientPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
public class ProxyCxfUtilTest {

    @InjectMocks
    ProxyCxfUtil proxyCxfUtil;
    @Mock
    protected DomibusProxyService domibusProxyService;
    private DomibusProxy domibusProxy;

    @BeforeEach
    public void setUp() {
        domibusProxy = new DomibusProxy();
        domibusProxy.setEnabled(true);
        domibusProxy.setHttpProxyHost("somehost");
        domibusProxy.setHttpProxyPort(8280);
        domibusProxy.setHttpProxyUser("someuser");
        domibusProxy.setHttpProxyPassword("somepassword");
        domibusProxy.setNonProxyHosts("NonProxyHosts");
    }

    @Test
    public void configureProxy() {
        HTTPClientPolicy httpClientPolicy = mock(HTTPClientPolicy.class);
        HTTPConduit httpConduit = mock(HTTPConduit.class);
        ProxyAuthorizationPolicy proxyAuthorizationPolicy = new ProxyAuthorizationPolicy();

        when(domibusProxyService.useProxy()).thenReturn(true);
        when(domibusProxyService.isProxyUserSet()).thenReturn(true);
        when(domibusProxyService.getDomibusProxy()).thenReturn(domibusProxy);
        // Use doNothing for void methods
        doNothing().when(httpClientPolicy).setProxyServer(anyString());
        doNothing().when(httpClientPolicy).setProxyServerPort(anyInt());
        doNothing().when(httpClientPolicy).setProxyServerType(any());
        doNothing().when(httpClientPolicy).setNonProxyHosts(anyString());
        doNothing().when(httpConduit).setProxyAuthorization(any(ProxyAuthorizationPolicy.class));

        // Call method under test
        proxyCxfUtil.configureProxy(httpClientPolicy, httpConduit);

        verify(httpClientPolicy).setProxyServer(domibusProxy.getHttpProxyHost());
        verify(httpClientPolicy).setProxyServerPort(domibusProxy.getHttpProxyPort());
        verify(httpClientPolicy).setProxyServerType(org.apache.cxf.transports.http.configuration.ProxyServerType.HTTP);
        verify(httpClientPolicy).setNonProxyHosts(domibusProxy.getNonProxyHosts());
        verify(httpConduit).setProxyAuthorization(any(ProxyAuthorizationPolicy.class));
    }

    @Test
    public void configureProxy_noProxy() {
        HTTPClientPolicy httpClientPolicy = mock(HTTPClientPolicy.class);
        HTTPConduit httpConduit = mock(HTTPConduit.class);
        when(domibusProxyService.useProxy()).thenReturn(false);

        proxyCxfUtil.configureProxy(httpClientPolicy, httpConduit);
        // No further verification needed as no proxy is set
    }
}
