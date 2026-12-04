package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.pmode.PModeArchiveInfo;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.ebms3.receiver.MSHWebserviceConfiguration;
import eu.domibus.core.ebms3.receiver.interceptor.CheckEBMSHeaderInterceptor;
import eu.domibus.core.ebms3.receiver.interceptor.SetDomainInInterceptor;
import eu.domibus.core.error.ErrorLogDao;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.SoapService;
import eu.domibus.messaging.PModeMismatchException;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.Bus;
import org.apache.cxf.ext.logging.LoggingFeature;
import org.apache.cxf.ext.logging.event.EventType;
import org.apache.cxf.ext.logging.event.LogEvent;
import org.apache.cxf.jaxws.DispatchImpl;
import org.apache.cxf.jaxws.EndpointImpl;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.transport.local.LocalConduit;
import org.apache.cxf.transport.local.LocalTransportFactory;
import org.apache.cxf.ws.security.SecurityConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.Dispatch;
import jakarta.xml.ws.Endpoint;
import jakarta.xml.ws.Service;
import jakarta.xml.ws.soap.SOAPBinding;
import jakarta.xml.ws.soap.SOAPFaultException;
import javax.xml.namespace.QName;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;


/**
 * @author draguio
 * @since 3.3
 */
public class SetPolicyInInterceptorIT extends AbstractTomcatTestIT {

    @Autowired
    SoapSampleUtil soapSampleUtil;

    @Autowired
    SetPolicyInServerInterceptor setPolicyInInterceptorServer;

    @Autowired
    SoapService soapService;

    @Autowired
    Ebms3Converter ebms3Converter;

    @Autowired
    SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    private Bus bus;

    @Autowired
    private MSHWebservice mshWebservice;

    @Autowired
    @Qualifier(MSHWebserviceConfiguration.MSH_BEAN_NAME)
    private Endpoint mshEndpoint;

    @Autowired
    private ErrorLogDao errorLogDao;

    private String originalSkiOrder;
    private String originalBstOrder;
    private byte[] originalPMode;
    private String originalProfilesActive;
    private String originalSkiEnabled;
    private String originalBstEnabled;

    @BeforeEach
    public void before() throws IOException, XmlProcessingException {
        PModeArchiveInfo currentPMode = pModeProvider.getCurrentPmode();
        originalPMode = currentPMode == null ? null : pModeProvider.getPModeFile(currentPMode.getId());
        originalSkiOrder = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_ski.order");
        originalBstOrder = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.order");
        originalProfilesActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalSkiEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_ski.enabled");
        originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        uploadPMode(SERVICE_PORT);
    }

    @AfterEach
    public void restoreConfiguration() throws XmlProcessingException {
        try {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_ski.order", originalSkiOrder);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.order", originalBstOrder);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_ski.enabled", originalSkiEnabled);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
        } finally {
            if (originalPMode == null) {
                deleteCurrentPMode();
            } else {
                pModeProvider.updatePModes(originalPMode, "restore PMode after security profile test");
            }
        }
    }

    @Test
    public void testHandleMessage() throws IOException {
        String filename = "SOAPMessage2.xml";

        // we disable encryption for this test because the message does not contain encrypted parts and otherwise the policy validation would fail
        String encryptionEnabled = domibusPropertyProvider.getProperty("domibus.security.encryption.enabled");
        domibusPropertyProvider.setBooleanProperty("domibus.security.encryption.enabled", false);

        try {
            SoapMessage sm = soapSampleUtil.createSoapMessage(filename, UUID.randomUUID() + "@domibus.eu");

            setPolicyInInterceptorServer.handleMessage(sm);

            final SecurityProfileConfiguration securityProfileConfiguration = (SecurityProfileConfiguration) sm.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            Assertions.assertEquals("http://www.w3.org/2001/04/xmldsig-more#rsa-sha256", securityProfileConfiguration.getSignatureInSignatureAlgorithm());
        } finally {
            domibusPropertyProvider.setProperty("domibus.security.encryption.enabled", encryptionEnabled);
        }
    }

    @Test
    public void testHandleMessageWithBinarySecurityToken() throws IOException, XmlProcessingException {
        String filename = "binarySecurityToken_incoming_message.xml";

        SoapMessage sm = soapSampleUtil.createSoapMessage(filename, UUID.randomUUID() + "@domibus.eu");

        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);


        try {
            enableSecurityProfiles();

            setPolicyInInterceptorServer.handleMessage(sm);

            final SecurityProfileConfiguration securityProfileConfiguration = (SecurityProfileConfiguration) sm.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            Assertions.assertEquals("http://www.w3.org/2001/04/xmldsig-more#rsa-sha256", securityProfileConfiguration.getSignatureInSignatureAlgorithm());
            Assertions.assertEquals("rsa_bst", securityProfileConfiguration.getSecurityProfile().getCode());

        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    public void testHandleMessageWithBinarySecurityTokenWhenNotMatchingSecurityProfileDefinedOnTheLeg() throws IOException, XmlProcessingException {
        String filename = "binarySecurityToken_incoming_message.xml";

        SoapMessage sm = soapSampleUtil.createSoapMessage(filename, UUID.randomUUID() + "@domibus.eu");

        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_profile_not_matching\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);


        try {
            enableSecurityProfiles();
            Fault failure = Assertions.assertThrows(Fault.class, () -> setPolicyInInterceptorServer.handleMessage(sm));
            assertSecurityProfileMismatch(failure, "rsa_profile_not_matching", "rsa_bst");

        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    public void testHandleMessageWithBinarySecurityTokenWhenMatchingSecurityProfileDefinedOnPartyOverridingLeg() throws IOException, XmlProcessingException {
        String filename = "binarySecurityToken_incoming_message.xml";

        SoapMessage sm = soapSampleUtil.createSoapMessage(filename, UUID.randomUUID() + "@domibus.eu");

        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_ski\"");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"", "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        try {
            enableSecurityProfiles();

            setPolicyInInterceptorServer.handleMessage(sm);

            final SecurityProfileConfiguration securityProfileConfiguration = (SecurityProfileConfiguration) sm.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            Assertions.assertEquals("http://www.w3.org/2001/04/xmldsig-more#rsa-sha256", securityProfileConfiguration.getSignatureInSignatureAlgorithm());
            Assertions.assertEquals("rsa_bst", securityProfileConfiguration.getSecurityProfile().getCode());
        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    public void testHandleMessageWithBinarySecurityTokenWhenNotMatchingSecurityProfileDefinedOnPartyAndNoProfileOnLeg() throws IOException, XmlProcessingException {
        String filename = "binarySecurityToken_incoming_message.xml";

        SoapMessage sm = soapSampleUtil.createSoapMessage(filename, UUID.randomUUID() + "@domibus.eu");

        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"", "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa_ski\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        try {
            enableSecurityProfiles();
            Fault failure = Assertions.assertThrows(Fault.class, () -> setPolicyInInterceptorServer.handleMessage(sm));
            assertSecurityProfileMismatch(failure, "rsa_ski", "rsa_bst");
        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    public void testHandleMessageWithBinarySecurityTokenWhenNotMatchingSecurityProfileDefinedOnPartyOverridingLeg() throws IOException, XmlProcessingException {
        String filename = "binarySecurityToken_incoming_message.xml";

        SoapMessage sm = soapSampleUtil.createSoapMessage(filename, UUID.randomUUID() + "@domibus.eu");

        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_bst\"");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"", "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa_ski\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        try {
            enableSecurityProfiles();
            Fault failure = Assertions.assertThrows(Fault.class, () -> setPolicyInInterceptorServer.handleMessage(sm));
            assertSecurityProfileMismatch(failure, "rsa_ski", "rsa_bst");
        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    public void testHandleMessageWhenPartyProfileIsConfiguredAndSecurityProfilesAreDisabled() throws IOException, XmlProcessingException {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa_ski\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        String encryptionEnabled = domibusPropertyProvider.getProperty("domibus.security.encryption.enabled");
        try {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setBooleanProperty("domibus.security.encryption.enabled", false);
            SoapMessage sm = soapSampleUtil.createSoapMessage("SOAPMessage2.xml", UUID.randomUUID() + "@domibus.eu");

            setPolicyInInterceptorServer.handleMessage(sm);

            SecurityProfileConfiguration configuration = (SecurityProfileConfiguration) sm.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            Assertions.assertTrue(configuration.isLegacyConfiguration());
            Assertions.assertEquals("rsa", configuration.getSecurityProfile().getCode());
            Assertions.assertEquals("rsa_ski", pModeProvider.getPartyByName("red_gw").getSecurityProfile());
        } finally {
            domibusPropertyProvider.setProperty("domibus.security.encryption.enabled", encryptionEnabled);
        }
    }

    @Test
    public void testHandleMessageWhenSecurityProfilesAreDisabledStillRejectsMismatchingLegProfile() throws IOException, XmlProcessingException {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_ski\"");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
        SoapMessage sm = soapSampleUtil.createSoapMessage("SOAPMessage2.xml", UUID.randomUUID() + "@domibus.eu");

        Fault failure = Assertions.assertThrows(Fault.class, () -> setPolicyInInterceptorServer.handleMessage(sm));

        assertSecurityProfileMismatch(failure, "rsa_ski", "rsa");
    }

    @Test
    public void testHandleMessageWithMatchingPartyProfileAndNoProfileOnLeg() throws IOException, XmlProcessingException {
        SoapMessage sm = soapSampleUtil.createSoapMessage("binarySecurityToken_incoming_message.xml", UUID.randomUUID() + "@domibus.eu");
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        try {
            enableSecurityProfiles();

            setPolicyInInterceptorServer.handleMessage(sm);

            SecurityProfileConfiguration configuration = (SecurityProfileConfiguration) sm.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            Assertions.assertEquals("rsa_bst", configuration.getSecurityProfile().getCode());
            Assertions.assertFalse(configuration.isLegacyConfiguration());
            Assertions.assertNull(pModeProvider.getLegConfigurationByName("pushTestcase1tc1Action").getSecurity().getSecurityProfile());
        } finally {
            disableSecurityProfiles();
        }
    }

    private void assertSecurityProfileMismatch(Fault failure, String configuredSecurityProfile, String messageSecurityProfile) {
        EbMS3Exception error = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
        Assertions.assertNotNull(error);
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, error.getEbMS3ErrorCode());
        Assertions.assertNotNull(ExceptionUtils.throwableOfType(error, PModeMismatchException.class));
        Assertions.assertEquals("The configured security profile [" + configuredSecurityProfile
                + "] for receiver party [red_gw] and candidate leg configurations [pushTestcase1tc1Action] does not match the message security profile [" + messageSecurityProfile + "]",
                error.getMessage());
    }

    @Test
    void testHandleMessageNull() throws IOException {

        String filename = "SOAPMessageNoMessaging.xml";
        SoapMessage sm = soapSampleUtil.createSoapMessage(filename, UUID.randomUUID() + "@domibus.eu");

        // handle message without adding any content
        Assertions.assertThrows(org.apache.cxf.interceptor.Fault.class, () -> setPolicyInInterceptorServer.handleMessage(sm));
    }

    @Test
    void sendingMultipleLegsSelectsByPriorityBeforeApplyingPartyOverride() throws Exception {
        configureMultiLegProfiles(true);
        uploadMultiLegPMode("rsa_bst", Map.of());

        String selectedLeg = selectSendingLeg();

        Assertions.assertEquals("pushTestcase1tc2Action", selectedLeg);
        SecurityProfileConfiguration profile = securityProfileProvider.getSecurityProfileConfigurationForSending(
                pModeProvider.getLegConfigurationByName(selectedLeg), pModeProvider.getPartyByName("red_gw"));
        Assertions.assertEquals("rsa_bst", profile.getSecurityProfile().getCode());
    }

    @Test
    void receivingMultipleLegsWithPartyOverrideUsesPriorityEvenWhenMessageMatchesAnotherLeg() throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of());

        Assertions.assertEquals("pushTestcase1tc2Action", selectReceivingLeg());
    }

    @Test
    void receivingMultipleLegsWithPartyOverrideUsesReceiverDomainPriority() throws Exception {
        configureMultiLegProfiles(false);
        uploadEquivalentLegPMode(Map.of());

        Assertions.assertEquals("pushTestcase1tc2ActionWithPayload", selectReceivingLeg());
    }

    @Test
    void receivingMultipleLegsWithoutPartyOverrideUsesMessageProfileInsteadOfPriority() throws Exception {
        configureMultiLegProfiles(true);
        uploadMultiLegPMode(null, Map.of());

        Assertions.assertEquals("pushTestcase1tc2ActionWithPayload", selectReceivingLeg());
    }

    @Test
    void receivingEquivalentLegsWithPartyOverrideAcceptsInactiveLegProfiles() throws Exception {
        String originalRsaEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa.enabled");
        try {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa.enabled", false);
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_ski.enabled", false);
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            uploadPMode(null, "dataset/pmode/PModeSecurityProfilesMultiLeg.xml", Map.of(
                    "<party name=\"red_gw\"", "<party name=\"red_gw\" securityProfile=\"rsa_bst\"",
                    "profile=\"rsa_bst\"", "profile=\"rsa\"",
                    "payloadProfile=\"MessageProfile\"", ""));
            Assertions.assertNull(pModeProvider.getLegConfigurationByName("pushTestcase1tc2Action").getPayloadProfile());
            Assertions.assertNull(pModeProvider.getLegConfigurationByName("pushTestcase1tc2ActionWithPayload").getPayloadProfile());
            Assertions.assertEquals(List.of("rsa_bst"), securityProfileProvider.getDefinedSecurityProfiles().stream()
                    .map(profile -> profile.getCode()).toList());

            String selectedLeg = selectReceivingLeg();

            Assertions.assertTrue(Set.of("pushTestcase1tc2Action", "pushTestcase1tc2ActionWithPayload").contains(selectedLeg));
            Assertions.assertEquals(selectedLeg, selectReceivingLeg());
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa.enabled", originalRsaEnabled);
        }
    }

    @Test
    void receivingSingleLegacyLegWithoutPartyOverridePreservesIncomingProfile() throws Exception {
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", Map.of("profile=\"rsa\"", ""));
        enableSecurityProfiles();
        SoapMessage message = soapSampleUtil.createSoapMessage("binarySecurityToken_incoming_message.xml",
                UUID.randomUUID() + "@domibus.eu");

        setPolicyInInterceptorServer.handleMessage(message);

        SecurityProfileConfiguration configuration = (SecurityProfileConfiguration) message.getExchange()
                .get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
        Assertions.assertEquals("rsa_bst", configuration.getSecurityProfile().getCode());
        Assertions.assertFalse(configuration.isLegacyConfiguration());
        Assertions.assertNull(pModeProvider.getPartyByName("red_gw").getSecurityProfile());
        Assertions.assertNull(pModeProvider.getLegConfigurationByName("pushTestcase1tc1Action").getSecurity().getSecurityProfile());
    }

    @Test
    void receivingMultipleLegsRejectsMessageProfileDifferentFromParty() throws Exception {
        configureMultiLegProfiles(true);
        uploadMultiLegPMode("rsa_ski", Map.of());

        Fault failure = Assertions.assertThrows(Fault.class, this::selectReceivingLeg);

        EbMS3Exception error = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
        Assertions.assertNotNull(error);
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, error.getEbMS3ErrorCode());
        Assertions.assertNotNull(ExceptionUtils.throwableOfType(error, PModeMismatchException.class));
        Assertions.assertTrue(error.getMessage().contains("receiver party [red_gw]"));
        Assertions.assertTrue(error.getMessage().contains("rsa_ski"));
        Assertions.assertTrue(error.getMessage().contains("rsa_bst"));
        Assertions.assertTrue(error.getMessage().contains("pushTestcase1tc2Action"));
        Assertions.assertTrue(error.getMessage().contains("pushTestcase1tc2ActionWithPayload"));
    }

    @Test
    void receivingPartyOverrideSelectsDeterministicEquivalentLegWhenProfilesTie() throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of("profile=\"rsa_bst\"", "profile=\"rsa_ski\""));
        String sendingLeg = selectSendingLeg();
        Assertions.assertTrue(Set.of("pushTestcase1tc2Action", "pushTestcase1tc2ActionWithPayload").contains(sendingLeg));

        Assertions.assertEquals("pushTestcase1tc2Action", selectReceivingLeg());
    }

    @Test
    void receivingPartyOverrideRejectsDifferentProcessingWithoutAnyPriorityCandidate() throws Exception {
        configureMultiLegProfiles(true);
        uploadMultiLegPMode("rsa_bst", Map.of("profile=\"rsa_ski\"", "", "profile=\"rsa_bst\"", ""));

        Fault failure = Assertions.assertThrows(Fault.class, this::selectReceivingLeg);
        EbMS3Exception error = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
        Assertions.assertNotNull(error);
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, error.getEbMS3ErrorCode());
        Assertions.assertNotNull(ExceptionUtils.throwableOfType(error, PModeMismatchException.class));

        Assertions.assertTrue(error.getMessage().contains("Ambiguous"));
        Assertions.assertTrue(error.getMessage().contains("payloadProfile"));
        Assertions.assertTrue(error.getMessage().contains("pushTestcase1tc2ActionWithPayload"));
    }

    @Test
    void receivingPartyOverrideRejectsDifferentPayloadProcessingInsteadOfChoosingByPriority() throws Exception {
        configureMultiLegProfiles(true);
        uploadMultiLegPMode("rsa_bst", Map.of());

        Fault failure = Assertions.assertThrows(Fault.class, this::selectReceivingLeg);
        EbMS3Exception error = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
        Assertions.assertNotNull(error);
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, error.getEbMS3ErrorCode());
        Assertions.assertNotNull(ExceptionUtils.throwableOfType(error, PModeMismatchException.class));

        Assertions.assertTrue(error.getMessage().contains("Ambiguous"));
        Assertions.assertTrue(error.getMessage().contains("payloadProfile"));
        Assertions.assertTrue(error.getMessage().contains("pushTestcase1tc2Action"));
        Assertions.assertTrue(error.getMessage().contains("pushTestcase1tc2ActionWithPayload"));
    }

    @ParameterizedTest(name = "ambiguousLegs={0}")
    @ValueSource(booleans = {false, true})
    void receivingPartyOverrideRejectionPreservesEbmsFault(boolean ambiguousLegs) throws Exception {
        configureMultiLegProfiles(true);
        uploadMultiLegPMode(ambiguousLegs ? "rsa_bst" : "rsa_ski", Map.of());
        when(backendConnectorProvider.getBackendConnector(anyString())).thenReturn(backendConnectorMock);
        backendConnectorMock.clear();
        String messageId = UUID.randomUUID() + "@domibus.eu";
        SOAPMessage request = soapSampleUtil.createSOAPMessage("binarySecurityToken_multiLeg_message.xml", messageId, false);

        // Reuse the production endpoint's interceptor and fault-handler chains. The local transport only
        // keeps the test on the calling thread; CXF still serializes the request and SOAP fault response.
        EndpointImpl reference = (EndpointImpl) mshEndpoint;
        Domain originalDomain = domainContextProvider.getCurrentDomain();
        Object originalWebServiceContext = ReflectionTestUtils.getField(mshWebservice, "context");
        AtomicReference<String> errorSignalMessageId = new AtomicReference<>();
        AtomicReference<LogEvent> serializedFault = new AtomicReference<>();
        // Observe the serialized server response with the same CXF feature as the production endpoint.
        LoggingFeature responseLogging = new LoggingFeature();
        responseLogging.setSender(event -> {
            if (event.getType() == EventType.FAULT_OUT) {
                serializedFault.set(event);
            }
        });
        EndpointImpl endpoint = new EndpointImpl(bus, mshWebservice);
        endpoint.setFeatures(List.of(responseLogging));
        endpoint.setTransportId(LocalTransportFactory.TRANSPORT_ID);
        Map<String, Object> properties = new HashMap<>(mshEndpoint.getProperties());
        properties.remove(SecurityConstants.TOKEN_STORE_CACHE_INSTANCE);
        endpoint.setProperties(properties);
        endpoint.setInInterceptors(new ArrayList<>(reference.getInInterceptors()));
        endpoint.getInInterceptors().add(new AbstractSoapInterceptor(Phase.RECEIVE) {
            {
                addBefore(SetDomainInInterceptor.class.getName());
            }

            @Override
            public void handleMessage(SoapMessage message) {
                // Local transport has no servlet request. Supply only the transport metadata that the
                // real domain interceptor reads, using the authenticated test's domain context.
                MockHttpServletRequest servletRequest = new MockHttpServletRequest();
                servletRequest.setParameter("domain", originalDomain.getCode());
                message.put("HTTP.REQUEST", servletRequest);
            }
        });
        endpoint.setOutInterceptors(reference.getOutInterceptors());
        endpoint.setInFaultInterceptors(reference.getInFaultInterceptors());
        endpoint.setOutFaultInterceptors(reference.getOutFaultInterceptors());
        endpoint.setHandlers(mshEndpoint.getBinding().getHandlerChain());
        String address = "local://receiving-profile-fault-" + UUID.randomUUID();
        try {
            endpoint.publish(address);
            QName serviceName = new QName("urn:domibus:test:receiving-profile", "ReceivingProfileService");
            QName portName = new QName("urn:domibus:test:receiving-profile", "ReceivingProfilePort");
            Service service = Service.create(serviceName);
            service.addPort(portName, SOAPBinding.SOAP12HTTP_BINDING, address);
            Dispatch<SOAPMessage> client = service.createDispatch(portName, SOAPMessage.class, Service.Mode.MESSAGE);
            client.getRequestContext().put(LocalConduit.DIRECT_DISPATCH, true);
            var cxfClient = ((DispatchImpl<SOAPMessage>) client).getClient();
            cxfClient.getInInterceptors().add(new CheckEBMSHeaderInterceptor());
            try {
                SOAPFaultException failure = Assertions.assertThrows(SOAPFaultException.class, () -> client.invoke(request));
                Assertions.assertNotNull(serializedFault.get(),
                        () -> "CXF must serialize the SOAP fault response: " + ExceptionUtils.getStackTrace(failure));
                Assertions.assertFalse(serializedFault.get().isTruncated());
                SOAPMessage response = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL)
                        .createMessage(null, new ByteArrayInputStream(serializedFault.get().getPayload().getBytes(StandardCharsets.UTF_8)));
                Assertions.assertTrue(response.getSOAPBody().hasFault());
                var messaging = soapService.getMessageWithSecurityProfileMetadata(
                        response.getSOAPPart().getEnvelope()).getEbms3Messaging();
                errorSignalMessageId.set(messaging.getSignalMessage().getMessageInfo().getMessageId());
                var errors = messaging.getSignalMessage().getError();
                Assertions.assertEquals(1, errors.size());
                var error = errors.iterator().next();
                Assertions.assertAll(
                        () -> Assertions.assertEquals("EBMS:0001", error.getErrorCode()),
                        () -> Assertions.assertEquals(messageId, error.getRefToMessageInError()),
                        () -> Assertions.assertTrue(error.getErrorDetail().contains(
                                ambiguousLegs ? "Ambiguous receiving leg configurations" : "does not match the message security profile"),
                                error.getErrorDetail()));
            } finally {
                cxfClient.destroy();
            }
        } finally {
            endpoint.stop();
            ReflectionTestUtils.setField(mshWebservice, "context", originalWebServiceContext);
            domainContextProvider.setCurrentDomain(originalDomain);
            errorLogDao.deleteAll(errorLogDao.getErrorsForMessage(messageId));
            if (errorSignalMessageId.get() != null) {
                errorLogDao.deleteAll(errorLogDao.findPaged(0, 10, "timestamp", true,
                        Map.of("errorSignalMessageId", errorSignalMessageId.get())));
            }
            backendConnectorMock.clear();
        }
    }

    @Test
    void receivingEquivalentLegacyLegsWithPartyOverrideSelectsDeterministicRepresentative() throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of("profile=\"rsa_ski\"", "", "profile=\"rsa_bst\"", ""));

        Assertions.assertEquals("pushTestcase1tc2Action", selectReceivingLeg());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("differentReceivingSettings")
    void receivingPartyOverrideRejectsDifferentEffectiveSettings(String setting, Map<String, String> replacements) throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(replacements);

        Fault failure = Assertions.assertThrows(Fault.class, this::selectReceivingLeg);
        EbMS3Exception error = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
        Assertions.assertNotNull(error);
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, error.getEbMS3ErrorCode());
        Assertions.assertNotNull(ExceptionUtils.throwableOfType(error, PModeMismatchException.class));

        Assertions.assertTrue(error.getMessage().contains("Ambiguous"));
        Assertions.assertTrue(error.getMessage().contains(setting), error.getMessage());
    }

    static Stream<Arguments> differentReceivingSettings() {
        return Stream.of(
                Arguments.of("payloadProfile", Map.of("(name=\"MessageProfileAlias\"\\s+maxSize=\")2147483647", "$11024")),
                Arguments.of("payloadProfile", Map.of("(name=\"businessContentPayloadAlias\"[^>]*mimeType=\")text/xml", "$1application/octet-stream")),
                Arguments.of("payloadProfile", Map.of("(name=\"businessContentPayloadAlias\"[^>]*required=\")true", "$1false")),
                Arguments.of("propertySet", Map.of("<propertySet name=\"ecodexPropertySetAlias\">[\\s\\S]*?</propertySet>",
                        "<propertySet name=\"ecodexPropertySetAlias\"><propertyRef property=\"originalSenderProperty\"/></propertySet>")),
                Arguments.of("reliability", Map.of(secondLegAttribute("reliability"), "$1noReliability\"",
                        "name=\"noReliability\" nonRepudiation=\"true\"", "name=\"noReliability\" nonRepudiation=\"false\"")),
                Arguments.of("receptionAwareness.duplicateDetection", Map.of(secondLegAttribute("receptionAwareness"), "$1otherAwareness\"",
                        "<reliability name=\"AS4Reliability\"", "<receptionAwareness name=\"otherAwareness\" retry=\"12;4;CONSTANT\" duplicateDetection=\"false\"/><reliability name=\"AS4Reliability\"")),
                Arguments.of("errorHandling.businessErrorNotifyConsumer", Map.of(secondLegAttribute("errorHandling"), "$1otherErrors\"",
                        "</errorHandlings>", "<errorHandling name=\"otherErrors\" errorAsResponse=\"true\" businessErrorNotifyProducer=\"true\" businessErrorNotifyConsumer=\"false\" deliveryFailureNotifyProducer=\"true\"/></errorHandlings>")),
                Arguments.of("asyncNotification", Map.of("<legConfiguration name=\"pushTestcase1tc2ActionWithPayload\"", "<legConfiguration name=\"pushTestcase1tc2ActionWithPayload\" asyncNotification=\"false\"")),
                Arguments.of("splitting", Map.of("<legConfiguration name=\"pushTestcase1tc2ActionWithPayload\"", "<legConfiguration name=\"pushTestcase1tc2ActionWithPayload\" splitting=\"split\"",
                        "<legConfigurations>", "<splittingConfigurations><splitting name=\"split\" fragmentSize=\"10\" compression=\"false\" joinInterval=\"10\"/></splittingConfigurations><legConfigurations>")));
    }

    private static String secondLegAttribute(String attribute) {
        return "(<legConfiguration name=\"pushTestcase1tc2ActionWithPayload\"[^>]*" + attribute + "=\")[^\"]*\"";
    }

    @Test
    void receivingPartyOverrideIgnoresSendingOnlyDifferences() throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of(secondLegAttribute("compressPayloads"), "$1false\"",
                secondLegAttribute("receptionAwareness"), "$1otherAwareness\"",
                "<reliability name=\"AS4Reliability\"", "<receptionAwareness name=\"otherAwareness\" retry=\"24;6;CONSTANT\" duplicateDetection=\"true\"/><reliability name=\"AS4Reliability\"",
                secondLegAttribute("errorHandling"), "$1otherErrors\"",
                "</errorHandlings>", "<errorHandling name=\"otherErrors\" errorAsResponse=\"false\" businessErrorNotifyProducer=\"false\" businessErrorNotifyConsumer=\"true\" deliveryFailureNotifyProducer=\"false\"/></errorHandlings>"));

        Assertions.assertEquals("pushTestcase1tc2Action", selectReceivingLeg());
    }

    @Test
    void receivingPartyOverrideAcceptsEquivalentMimeTypeCase() throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of(
                "(name=\"businessContentPayloadAlias\"[^>]*mimeType=\")text/xml", "$1TEXT/XML"));

        Assertions.assertEquals("pushTestcase1tc2Action", selectReceivingLeg());
    }

    @Test
    void receivingPartyOverrideAcceptsEquivalentCidRegexWhitespace() throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of(
                "(name=\"businessContentPayload\"[^>]*cid=\")cid:message", "$1regex(cid:message.*)",
                "(name=\"businessContentPayloadAlias\"[^>]*cid=\")cid:message", "$1regex( cid:message.* )"));

        Assertions.assertEquals("pushTestcase1tc2Action", selectReceivingLeg());
    }

    @ParameterizedTest
    @ValueSource(strings = {"regex(text/.*)", "text/x.ml"})
    void receivingPartyOverrideRejectsDifferentMimeRegularExpressions(String mimeType) throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of(
                "(name=\"businessContentPayload\"[^>]*mimeType=\")text/xml", "$1" + mimeType,
                "(name=\"businessContentPayloadAlias\"[^>]*mimeType=\")text/xml", "$1" + mimeType.replace("text/", "TEXT/")));

        Fault failure = Assertions.assertThrows(Fault.class, this::selectReceivingLeg);
        EbMS3Exception error = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
        Assertions.assertNotNull(error);
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, error.getEbMS3ErrorCode());
        Assertions.assertTrue(error.getMessage().contains("payloadProfile"), error.getMessage());
    }

    @Test
    void receivingPartyOverrideOrdersEquivalentLegNamesIgnoringCase() throws Exception {
        configureMultiLegProfiles(true);
        uploadPMode(null, "dataset/pmode/PModeSecurityProfilesEquivalentLegs.xml", Map.of(
                "<party name=\"red_gw\"", "<party name=\"red_gw\" securityProfile=\"rsa_bst\"",
                "profile=\"rsa_bst\"", "profile=\"rsa_ski\"",
                "name=\"pushTestcase1tc2Action\"", "name=\"aEquivalentLeg\"",
                "name=\"pushTestcase1tc2ActionWithPayload\"", "name=\"BEquivalentLeg\""));

        Assertions.assertEquals("aEquivalentLeg", selectReceivingLeg());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cidRulesWithRegexMime")
    void receivingPartyOverrideComparesCidAsPatternWhenMimeUsesRegex(String scenario, String firstCid,
                                                                   String secondCid, boolean equivalent) throws Exception {
        configureMultiLegProfiles(true);
        uploadEquivalentLegPMode(Map.of(
                "(name=\"businessContentPayload\"[^>]*cid=\")cid:message", "$1" + firstCid,
                "(name=\"businessContentPayloadAlias\"[^>]*cid=\")cid:message", "$1" + secondCid,
                "mimeType=\"text/xml\"", "mimeType=\"regex(text/.*)\""));

        if (equivalent) {
            Assertions.assertEquals("pushTestcase1tc2Action", selectReceivingLeg());
        } else {
            Fault failure = Assertions.assertThrows(Fault.class, this::selectReceivingLeg);
            EbMS3Exception error = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
            Assertions.assertNotNull(error);
            Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, error.getEbMS3ErrorCode());
            Assertions.assertTrue(error.getMessage().contains("payloadProfile"), error.getMessage());
        }
    }

    static Stream<Arguments> cidRulesWithRegexMime() {
        return Stream.of(
                Arguments.of("different case-sensitive CID patterns", "cid:Message.*", "cid:message.*", false),
                Arguments.of("equivalent literal CID case", "cid:MESSAGE", "cid:message", true),
                Arguments.of("equivalent CID whitespace", "cid:message", "cid: message", true));
    }

    private void uploadEquivalentLegPMode(Map<String, String> replacements) throws Exception {
        Map<String, String> toReplace = new HashMap<>(replacements);
        toReplace.put("<party name=\"red_gw\"", "<party name=\"red_gw\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeSecurityProfilesEquivalentLegs.xml", toReplace);
        Assertions.assertEquals("MessageProfile", pModeProvider.getLegConfigurationByName("pushTestcase1tc2Action").getPayloadProfile().getName());
        Assertions.assertEquals("MessageProfileAlias", pModeProvider.getLegConfigurationByName("pushTestcase1tc2ActionWithPayload").getPayloadProfile().getName());
    }

    @Test
    void receivingMultipleLegsWithPartyProfileStillRejectsWhenProfilesAreInactive() throws Exception {
        configureMultiLegProfiles(true);
        uploadMultiLegPMode("rsa_bst", Map.of());
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);

        Fault failure = Assertions.assertThrows(Fault.class, this::selectReceivingLeg);

        PModeMismatchException error = ExceptionUtils.throwableOfType(failure, PModeMismatchException.class);
        Assertions.assertNotNull(error);
        Assertions.assertTrue(error.getMessage().contains("Multiple leg candidates found"));
    }

    private void configureMultiLegProfiles(boolean skiFirst) {
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa_ski.order", skiFirst ? "1" : "2");
        domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.order", skiFirst ? "2" : "1");
        enableSecurityProfiles();
    }

    private void uploadMultiLegPMode(String partySecurityProfile, Map<String, String> replacements) throws Exception {
        Map<String, String> toReplace = new HashMap<>(replacements);
        if (partySecurityProfile != null) {
            toReplace.put("<party name=\"red_gw\"", "<party name=\"red_gw\" securityProfile=\"" + partySecurityProfile + "\"");
        }
        uploadPMode(null, "dataset/pmode/PModeSecurityProfilesMultiLeg.xml", toReplace);
        LegConfiguration firstLeg = pModeProvider.getLegConfigurationByName("pushTestcase1tc2Action");
        LegConfiguration secondLeg = pModeProvider.getLegConfigurationByName("pushTestcase1tc2ActionWithPayload");
        Assertions.assertNull(firstLeg.getPayloadProfile());
        Assertions.assertEquals("MessageProfile", secondLeg.getPayloadProfile().getName());
    }

    private String selectSendingLeg() throws Exception {
        SoapMessage message = soapSampleUtil.createSoapMessage("binarySecurityToken_multiLeg_message.xml", UUID.randomUUID() + "@domibus.eu");
        var messaging = soapService.getMessageWithSecurityProfileMetadata(soapService.getSoapEnvelope(message)).getEbms3Messaging();
        return pModeProvider.findUserMessageExchangeContext(ebms3Converter.convertFromEbms3(messaging.getUserMessage()),
                MSHRole.SENDING, ProcessingType.PUSH, null, null).getLeg();
    }

    private String selectReceivingLeg() throws Exception {
        SoapMessage message = soapSampleUtil.createSoapMessage("binarySecurityToken_multiLeg_message.xml", UUID.randomUUID() + "@domibus.eu");
        setPolicyInInterceptorServer.handleMessage(message);
        return MessageExchangeConfiguration.fromPmodeKey((String) message.getExchange().get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).getLeg();
    }

    private void enableSecurityProfiles() {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        //we enable 2 security profiles before activating the security profiles; this is needed so that the security profiles are correctly initialized
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", true);
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", true);

        domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
    }

    private void disableSecurityProfiles() {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
        //we disable the 2 security profiles we enabled above
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", false);
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", false);
    }

}
