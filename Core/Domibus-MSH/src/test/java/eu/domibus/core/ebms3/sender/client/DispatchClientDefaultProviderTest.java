package eu.domibus.core.ebms3.sender.client;

import eu.domibus.api.crypto.TLSMshCertificateManager;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.proxy.DomibusProxy;
import eu.domibus.api.proxy.DomibusProxyService;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.cxf.DomibusBus;
import eu.domibus.core.cxf.DomibusHTTPConduitFactory;
import eu.domibus.core.proxy.ProxyCxfUtil;
import org.apache.cxf.configuration.jsse.TLSClientParameters;
import org.apache.cxf.endpoint.Client;
import org.apache.cxf.endpoint.Endpoint;
import org.apache.cxf.endpoint.EndpointException;
import org.apache.cxf.jaxws.DispatchImpl;
import org.apache.cxf.service.ServiceImpl;
import org.apache.cxf.service.model.EndpointInfo;
import org.apache.cxf.transport.http.HTTPConduit;
import org.apache.cxf.transports.http.configuration.ConnectionType;
import org.apache.cxf.transports.http.configuration.HTTPClientPolicy;
import org.apache.cxf.ws.policy.PolicyConstants;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.Dispatch;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_CONNECTION_KEEP_ALIVE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@SuppressWarnings({"DataFlowIssue"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DispatchClientDefaultProviderTest {

    @Mock
    private TLSMshCertificateManager tlsMshCertificateManager;

    @Mock
    private Executor taskExecutor;

    @Mock
    SecurityProfileHelper securityProfileHelper;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected DomibusProxyService domibusProxyService;

    @Mock
    protected ProxyCxfUtil proxyUtil;

    @Mock
    protected DomibusHTTPConduitFactory domibusHTTPConduitFactory;

    @InjectMocks
    DispatchClientDefaultProvider dispatchClientDefaultProvider;

    String connectionTimeout = "10";
    String receiveTimeout = "60";
    String allowChunking = "true";
    String keepAlive = "true";
    String chunkingThreshold = "100";

    private void prepareHTTPClientPolicyExpectations() {
        when(domibusPropertyProvider.getProperty(DispatchClientDefaultProvider.DOMIBUS_DISPATCHER_CONNECTIONTIMEOUT)).thenReturn(connectionTimeout);
        when(domibusPropertyProvider.getProperty(DispatchClientDefaultProvider.DOMIBUS_DISPATCHER_RECEIVETIMEOUT)).thenReturn(receiveTimeout);
        when(domibusPropertyProvider.getProperty(DispatchClientDefaultProvider.DOMIBUS_DISPATCHER_ALLOWCHUNKING)).thenReturn(allowChunking);
        when(domibusPropertyProvider.getProperty(DispatchClientDefaultProvider.DOMIBUS_DISPATCHER_CHUNKINGTHRESHOLD)).thenReturn(chunkingThreshold);
        when(domibusPropertyProvider.getProperty(DOMIBUS_DISPATCHER_CONNECTION_KEEP_ALIVE)).thenReturn(keepAlive);
    }

    @Test
    public void testSetHttpClientPolicy(@Mock HTTPClientPolicy httpClientPolicy) {

        prepareHTTPClientPolicyExpectations();

        dispatchClientDefaultProvider.setHttpClientPolicy(httpClientPolicy);
        verify(httpClientPolicy).setConnectionTimeout(Integer.parseInt(connectionTimeout));
        verify(httpClientPolicy).setReceiveTimeout(Integer.parseInt(receiveTimeout));
        verify(httpClientPolicy).setAllowChunking(Boolean.parseBoolean(allowChunking));
        verify(httpClientPolicy).setConnection(ConnectionType.KEEP_ALIVE);
        verify(httpClientPolicy).setChunkingThreshold(Integer.parseInt(chunkingThreshold));
    }

    @SuppressWarnings("WriteOnlyObject")
    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetClient(@Mock TLSClientParameters tlsClientParameters,
            @Mock DispatchImpl<SOAPMessage> dispatch,
            @Mock Client client,
            @Mock HTTPConduit httpConduit,
            @Mock HTTPClientPolicy httpClientPolicy,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws EndpointException {

        Map<String, Object> requestContext = new HashMap<>();
        Endpoint clientEndpoint = new org.apache.cxf.endpoint.EndpointImpl(new DomibusBus(), new ServiceImpl(), new EndpointInfo());
        String endpoint = "https://tbd";
        String algorithm = "algorithm";
        String pModeKey = "pModeKey";
        DomibusProxy domibusProxy = new DomibusProxy();
        domibusProxy.setEnabled(true);
        domibusProxy.setHttpProxyHost("localhost");
        domibusProxy.setHttpProxyPort(8090);
        domibusProxy.setHttpProxyUser("proxyuser");
        domibusProxy.setHttpProxyPassword("proxypassword");
        domibusProxy.setNonProxyHosts("localhost,127.0.0.1");

        final String domain = "default";

        when(dispatchClientDefaultProvider.createWSServiceDispatcher(endpoint)).thenReturn(dispatch);

        when(dispatch.getRequestContext()).thenReturn(requestContext);

        when(dispatch.getClient()).thenReturn(client);

        when(client.getEndpoint()).thenReturn(clientEndpoint);

        when(client.getConduit()).thenReturn(httpConduit);

        when(httpConduit.getClient()).thenReturn(httpClientPolicy);

        when(tlsMshCertificateManager.getTlsClientParameters(domain)).thenReturn(tlsClientParameters);

        Dispatch<SOAPMessage> result = dispatchClientDefaultProvider.getClient(domain, endpoint, false, securityProfileConfiguration, pModeKey, false).get();

        verify(httpConduit).setClient(httpClientPolicy);

        verify(httpConduit).setTlsClientParameters(tlsClientParameters);

        verify(proxyUtil).configureProxy(((HTTPClientPolicy) any()), ((HTTPConduit) any()));

        assertEquals(dispatch, result);

        assertEquals(pModeKey, requestContext.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY));
        verify(dispatchClientDefaultProvider).createWSServiceDispatcher(endpoint);

        verify(dispatch, times(2)).getRequestContext();

        verify(dispatch).getClient();

        verify(client).getEndpoint();

        verify(client).getConduit();

        verify(httpConduit).getClient();

        verify(dispatchClientDefaultProvider).setHttpClientPolicy(httpClientPolicy);

        verify(tlsMshCertificateManager).getTlsClientParameters(domain);
    }
}
