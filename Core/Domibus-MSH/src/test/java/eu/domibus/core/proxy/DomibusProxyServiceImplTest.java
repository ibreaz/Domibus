package eu.domibus.core.proxy;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusProxyServiceImplTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusProxyServiceImplTest.class);

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @InjectMocks
    DomibusProxyServiceImpl domibusProxyService;

    @Test
    void initDomibusProxyMissingHostTest() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROXY_ENABLED)).thenReturn(true);
        Assertions.assertThrows(DomibusCoreException.class, () -> domibusProxyService.initDomibusProxy());
    }

    @Test
    void initDomibusProxyMissingPortTest() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROXY_ENABLED)).thenReturn(true);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_HTTP_HOST)).thenReturn("12.13.14.15");
        Assertions.assertThrows(DomibusCoreException.class, () -> domibusProxyService.initDomibusProxy());
    }

    @Test
    public void initDomibusProxyTest() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROXY_ENABLED)).thenReturn(true);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_HTTP_HOST)).thenReturn("12.13.14.15");
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROXY_HTTP_PORT)).thenReturn(8012);
        domibusProxyService.initDomibusProxy();
    }

    @Test
    void initDomibusProxyMissingPasswordTest() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROXY_ENABLED)).thenReturn(true);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_HTTP_HOST)).thenReturn("12.13.14.15");
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROXY_HTTP_PORT)).thenReturn(8012);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_USER)).thenReturn("idragusa");
        Assertions.assertThrows(DomibusCoreException. class, () -> domibusProxyService.initDomibusProxy());
    }

    @Test
    public void initDomibusProxyAuthTest() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROXY_ENABLED)).thenReturn(true);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_HTTP_HOST)).thenReturn("12.13.14.15");
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROXY_HTTP_PORT)).thenReturn(8012);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_USER)).thenReturn("idragusa");
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_PASSWORD)).thenReturn("pass");
        when(domibusPropertyProvider.getProperty(DOMIBUS_PROXY_NON_PROXY_HOSTS)).thenReturn("localhost");
        domibusProxyService.initDomibusProxy();
        Assertions.assertTrue(domibusProxyService.getDomibusProxy().isEnabled());
        Assertions.assertEquals("12.13.14.15", domibusProxyService.getDomibusProxy().getHttpProxyHost());
        Assertions.assertEquals(new Integer("8012"), domibusProxyService.getDomibusProxy().getHttpProxyPort());
        Assertions.assertEquals("idragusa", domibusProxyService.getDomibusProxy().getHttpProxyUser());
        Assertions.assertEquals("pass", domibusProxyService.getDomibusProxy().getHttpProxyPassword());
        Assertions.assertEquals("localhost", domibusProxyService.getDomibusProxy().getNonProxyHosts());
    }
}


