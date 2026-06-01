package eu.domibus.core.proxy;

import eu.domibus.api.proxy.DomibusProxy;
import eu.domibus.api.proxy.DomibusProxyService;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.client.CredentialsProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


/**
 * @author idragusa
 * @since 4.0
 */

@ExtendWith(MockitoExtension.class)
public class ProxyUtilTest {


    @InjectMocks
    ProxyUtil proxyUtil;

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
    public void getConfiguredCredentialsProvider() {
        Mockito.when(domibusProxyService.getDomibusProxy()).thenReturn(domibusProxy);
        Mockito.when(domibusProxyService.useProxy()).thenReturn(true);
        Mockito.when(domibusProxyService.isProxyUserSet()).thenReturn(true);

        CredentialsProvider credentialsProvider = proxyUtil.getConfiguredCredentialsProvider();
        Assertions.assertEquals("someuser", credentialsProvider.getCredentials(AuthScope.ANY).getUserPrincipal().getName());

        Mockito.verify(domibusProxyService).getDomibusProxy();
        Mockito.verify(domibusProxyService).useProxy();
        Mockito.verify(domibusProxyService).isProxyUserSet();
    }


    @Test
    public void getConfiguredCredentialsProvider_noProxy() {
        Mockito.when(domibusProxyService.useProxy()).thenReturn(false);

        CredentialsProvider credentialsProvider = proxyUtil.getConfiguredCredentialsProvider();
        Assertions.assertNull(credentialsProvider);

        Mockito.verify(domibusProxyService).useProxy();
    }


    @Test
    public void getConfiguredCredentialsProvider_noProxyUserSet() {
        Mockito.when(domibusProxyService.useProxy()).thenReturn(true);
        Mockito.when(domibusProxyService.isProxyUserSet()).thenReturn(false);

        CredentialsProvider credentialsProvider = proxyUtil.getConfiguredCredentialsProvider();
        Assertions.assertNull(credentialsProvider);

        Mockito.verify(domibusProxyService).useProxy();
        Mockito.verify(domibusProxyService).isProxyUserSet();
    }


    @Test
    public void getConfiguredProxy() {
        Mockito.when(domibusProxyService.getDomibusProxy()).thenReturn(domibusProxy);
        Mockito.when(domibusProxyService.useProxy()).thenReturn(true);

        HttpHost httpHost = proxyUtil.getConfiguredProxy();
        Assertions.assertEquals(8280, httpHost.getPort());
        Assertions.assertEquals("somehost", httpHost.getHostName());

        Mockito.verify(domibusProxyService).getDomibusProxy();
        Mockito.verify(domibusProxyService).useProxy();
    }


    @Test
    public void getConfiguredProxy_null() {
        Mockito.when(domibusProxyService.useProxy()).thenReturn(false);

        HttpHost httpHost = proxyUtil.getConfiguredProxy();
        Assertions.assertNull(httpHost);

        Mockito.verify(domibusProxyService).useProxy();
    }

}

