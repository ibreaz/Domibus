package eu.domibus.archive.client.configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.crypto.TLSGenericSSLContext;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.archive.client.api.ArchiveWebhookApi;
import eu.domibus.archive.client.invoker.auth.HttpBasicAuth;
import eu.domibus.api.proxy.DomibusProxyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EArchiveConfigurationTest {
    @InjectMocks
    private EArchiveConfiguration eArchiveConfiguration;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private DomibusProxyService domibusProxyService;
    @Mock
    private ObjectMapper objectMapper;
    @Mock
    DomainContextProvider domainContextProvider;
    @Mock
    TLSGenericSSLContext tlsGenericSSLContext;

    @Test
    void initializeEarchivingClientApi() throws Exception {
        when(domibusPropertyProvider.getProperty(DOMIBUS_EARCHIVE_NOTIFICATION_URL)).thenReturn("url");
        when(domibusPropertyProvider.getProperty(DOMIBUS_EARCHIVE_NOTIFICATION_USERNAME)).thenReturn("username");
        when(domibusPropertyProvider.getProperty(DOMIBUS_EARCHIVE_NOTIFICATION_PASSWORD)).thenReturn("password");

        ArchiveWebhookApi archiveWebhookApi = eArchiveConfiguration.getEarchivingClientApi();

        HttpBasicAuth basicAuth = (HttpBasicAuth) archiveWebhookApi
                .getApiClient()
                .getAuthentications()
                .values()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No Authentication found"));
        assertEquals("username", basicAuth.getUsername());
        assertEquals("password", basicAuth.getPassword());
    }
}
