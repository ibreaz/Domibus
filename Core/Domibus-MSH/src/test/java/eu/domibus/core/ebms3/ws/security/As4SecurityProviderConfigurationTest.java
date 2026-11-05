package eu.domibus.core.ebms3.ws.security;

import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.property.CorePropertyMetadataManagerImpl;
import eu.domibus.core.cxf.DomibusBus;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.ebms3.receiver.MSHWebserviceConfiguration;
import org.apache.cxf.jaxws.EndpointImpl;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.bus.managers.PhaseManagerImpl;
import org.apache.cxf.ws.security.wss4j.PolicyBasedWSS4JInInterceptor;
import org.apache.cxf.ws.security.wss4j.PolicyBasedWSS4JOutInterceptor;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Verifies the opt-in default and provider selection wiring on AS4 endpoint chains.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class As4SecurityProviderConfigurationTest {

    /** Checks that the force option is global, requires restart and defaults to disabled. */
    @Test
    public void bouncyCastleSelectionPropertyIsGlobalReadOnlyAndDisabledByDefault() throws Exception {
        DomibusPropertyMetadata metadata = new CorePropertyMetadataManagerImpl().getKnownProperties()
                .get(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE);
        assertNotNull(metadata);
        assertEquals("BOOLEAN", metadata.getType());
        assertTrue(metadata.isOnlyGlobal());
        assertFalse(metadata.isWritable());
        Properties defaults = new Properties();
        try (InputStream input = getClass().getResourceAsStream("/config/domibus-default.properties")) {
            assertNotNull(input);
            defaults.load(input);
        }
        assertEquals("false", defaults.getProperty(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE));
    }

    /** Checks the production endpoint factory wires provider selection on all AS4 chains. */
    @Test
    public void serverSelectsProviderForRequestsResponsesAndFaults() throws Exception {
        As4SecurityProviderInterceptor provider = new As4SecurityProviderInterceptor(mock(DomibusPropertyProvider.class));
        DomibusBus bus = new DomibusBus();
        try {
            Method factory = null;
            for (Method method : MSHWebserviceConfiguration.class.getMethods()) {
                if ("msh".equals(method.getName())) {
                    factory = method;
                }
            }
            assertNotNull(factory);
            Class<?>[] types = factory.getParameterTypes();
            Object[] arguments = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                if (types[i] == As4SecurityProviderInterceptor.class) {
                    arguments[i] = provider;
                } else if (types[i] == DomibusBus.class) {
                    arguments[i] = bus;
                } else if (types[i] == MSHWebservice.class) {
                    arguments[i] = new MSHWebservice();
                } else {
                    arguments[i] = mock(types[i]);
                }
            }
            EndpointImpl endpoint = (EndpointImpl) factory.invoke(new MSHWebserviceConfiguration(), arguments);
            assertTrue(endpoint.getInInterceptors().contains(provider));
            assertTrue(endpoint.getOutInterceptors().contains(provider));
            assertTrue(endpoint.getInFaultInterceptors().contains(provider));
            assertTrue(endpoint.getOutFaultInterceptors().contains(provider));
        } finally {
            bus.shutdown(true);
        }
    }

    /** Checks the external AS4 client has provider selection while the local dispatch client is unchanged. */
    @Test
    public void clientSelectsProviderOnlyForExternalAs4Endpoint() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try (InputStream input = getClass().getResourceAsStream("/META-INF/resources/WEB-INF/cxf-endpoint.xml")) {
            assertNotNull(input);
            Document document = factory.newDocumentBuilder().parse(input);
            NodeList clients = document.getElementsByTagNameNS("http://cxf.apache.org/jaxws", "client");
            assertEquals(2, clients.getLength());
            for (int i = 0; i < clients.getLength(); i++) {
                Element client = (Element) clients.item(i);
                boolean external = "{http://domibus.eu}msh-dispatch".equals(client.getAttribute("id"));
                for (String direction : new String[]{"inInterceptors", "outInterceptors",
                        "inFaultInterceptors", "outFaultInterceptors"}) {
                    NodeList groups = client.getElementsByTagNameNS("http://cxf.apache.org/jaxws", direction);
                    int providerRefs = 0;
                    for (int j = 0; j < groups.getLength(); j++) {
                        NodeList refs = ((Element) groups.item(j)).getElementsByTagNameNS(
                                "http://www.springframework.org/schema/beans", "ref");
                        for (int k = 0; k < refs.getLength(); k++) {
                            if ("as4SecurityProviderInterceptor".equals(((Element) refs.item(k)).getAttribute("bean"))) {
                                providerRefs++;
                            }
                        }
                    }
                    assertEquals(external ? 1 : 0, providerRefs, client.getAttribute("id") + ": " + direction);
                }
            }
        }
    }

    /** Checks CXF ordering exposes the exchange provider before policy-based WS-Security starts. */
    @Test
    public void providerSelectionPrecedesPolicySecurityInBothDirections() {
        As4SecurityProviderInterceptor provider = new As4SecurityProviderInterceptor(mock(DomibusPropertyProvider.class));
        PhaseManagerImpl phases = new PhaseManagerImpl();
        PolicyBasedWSS4JInInterceptor incoming = new PolicyBasedWSS4JInInterceptor();
        PhaseInterceptorChain inChain = new PhaseInterceptorChain(phases.getInPhases());
        inChain.add(incoming);
        inChain.add(provider);
        List<Object> ordered = new ArrayList<>();
        inChain.forEach(ordered::add);
        assertTrue(ordered.indexOf(provider) < ordered.indexOf(incoming));

        PolicyBasedWSS4JOutInterceptor outgoing = new PolicyBasedWSS4JOutInterceptor();
        PhaseInterceptorChain outChain = new PhaseInterceptorChain(phases.getOutPhases());
        outChain.add(outgoing);
        outChain.add(provider);
        ordered.clear();
        outChain.forEach(ordered::add);
        assertTrue(ordered.indexOf(provider) < ordered.indexOf(outgoing));
    }
}
