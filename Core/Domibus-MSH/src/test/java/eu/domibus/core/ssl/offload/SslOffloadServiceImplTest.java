package eu.domibus.core.ssl.offload;

import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.cxf.transport.http.Address;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.net.URL;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_CONNECTION_CXF_SSL_OFFLOAD_ENABLE;
import static org.mockito.Mockito.when;

/**
 * @author Sebastian-Ion TINCU
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SslOffloadServiceImplTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @InjectMocks
    private SslOffloadServiceImpl sslOffloadService;

    @Test
    public void testIsSslOffloadEnabled_nullUrl() {
        // WHEN
        boolean sslOffloadEnabled = sslOffloadService.isSslOffloadEnabled(null);

        // THEN
        Assertions.assertFalse(sslOffloadEnabled, "Should have returned false if passing null when checking whether the SSL offload is enabled or not");
    }

    @Test
    public void testIsSslOffloadEnabled_httpUrl() throws Exception {
        // GIVEN
        URL unsecureUrl = new URL("http://ec.europa.eu");

        // WHEN
        boolean sslOffloadEnabled = sslOffloadService.isSslOffloadEnabled(unsecureUrl);

        // THEN
        Assertions.assertFalse(sslOffloadEnabled, "Should have returned false if passing an HTTP URL when checking whether the SSL offload is enabled or not");
    }

    @Test
    public void testIsSslOffloadEnabled_sslDomibusPropertyOff() throws Exception {
        // GIVEN
        URL secureUrl = new URL("https://ec.europa.eu");
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_CONNECTION_CXF_SSL_OFFLOAD_ENABLE)).thenReturn(Boolean.FALSE);

        // WHEN
        boolean sslOffloadEnabled = sslOffloadService.isSslOffloadEnabled(secureUrl);

        // THEN
        Assertions.assertFalse(sslOffloadEnabled, "Should have returned false if the SSL Domibus property is off (even if passing an HTTPS URL) when checking whether the SSL offload is enabled or not");
    }

    @Test
    public void testIsSslOffloadEnabled() throws Exception {
        // GIVEN
        URL secureUrl = new URL("https://ec.europa.eu");
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_CONNECTION_CXF_SSL_OFFLOAD_ENABLE)).thenReturn(Boolean.TRUE);

        // WHEN
        boolean sslOffloadEnabled = sslOffloadService.isSslOffloadEnabled(secureUrl);

        // THEN
        Assertions.assertTrue(sslOffloadEnabled, "Should have returned true if the SSL Domibus property is on and if passing an HTTPS URL when checking whether the SSL offload is enabled or not");
    }

    @Test
    public void offloadAddress_replacesAddress() throws Exception {
        // GIVEN
        Address secureAddress = new Address("https://ec.europa.eu");

        // WHEN
        Address result = sslOffloadService.offload(secureAddress);

        // THEN
        Assertions.assertNotSame(secureAddress, result, "Should have replaced the address when offloading");
    }

    @Test
    public void offloadAddress_switchesAddressToHttp() throws Exception {
        // GIVEN
        Address secureAddress = new Address("https://ec.europa.eu");

        // WHEN
        Address result = sslOffloadService.offload(secureAddress);

        // THEN
        Assertions.assertEquals("http://ec.europa.eu", result.getString(), "Should have switched the address URL to HTTP when offloading");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void offloadAddress_revertsProtocolToHttps() throws Exception {
        // GIVEN
        Address secureAddress = new Address("https://ec.europa.eu");

        // WHEN
        Address result = sslOffloadService.offload(secureAddress);

        // THEN
        Assertions.assertEquals("https", result.getURL().getProtocol(), "Should have reverted the address URL protocol back to HTTPS");
    }

}
