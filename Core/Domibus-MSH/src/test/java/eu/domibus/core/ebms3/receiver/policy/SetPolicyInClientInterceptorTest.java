package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.ebms3.model.Ebms3UserMessage;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.core.message.SoapService;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.interceptor.InterceptorChain;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.Element;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;
import static eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class SetPolicyInClientInterceptorTest {
    private static final byte[] SOAP_ENVELOPE_BYTES = "<soap/>".getBytes(StandardCharsets.UTF_8);

    @Mock
    private WSS4JInInterceptor wss4JInInterceptor;
    @Mock
    private MessageSecurityPrevalidationInterceptor messageSecurityPrevalidationInterceptor;
    @Mock
    private SoapUtil soapUtil;
    @Mock
    private SoapService soapService;
    @Mock
    private SecurityProfileHelper securityProfileHelper;
    @Mock
    private SecurityProfileProviderImpl securityProfileProvider;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private SoapMessage message;
    @Mock
    private Exchange exchange;
    @Mock
    private InterceptorChain interceptorChain;
    @Mock
    private Element soapEnvelope;

    @InjectMocks
    private SetPolicyInClientInterceptor interceptor;

    @BeforeEach
    void setUp() throws Exception {
        ReflectionTestUtils.setField(interceptor, "soapService", soapService);
        when(message.getExchange()).thenReturn(exchange);
        when(message.getInterceptorChain()).thenReturn(interceptorChain);
        when(exchange.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn("sender:receiver:service:action::leg");
        when(securityProfileHelper.getIncomingSecurityConfigurationAsMap(any(), anyBoolean())).thenReturn(Collections.emptyMap());
        when(soapService.getSoapEnvelopeBytes(message)).thenReturn(SOAP_ENVELOPE_BYTES);
    }

    @AfterEach
    void tearDown() {
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.remove();
    }

    @Test
    void handleMessage_usesExchangeConfiguration_forSignalAndFaultResponsesWhenIncomingProfileDetectionIsDisabled() throws Exception {
        SecurityProfileConfiguration expectedConfiguration = securityProfileConfiguration("rsa");
        Ebms3Messaging signalMessaging = new Ebms3Messaging();
        signalMessaging.setSignalMessage(new Ebms3SignalMessage());
        Ebms3MessagingWithSecurityProfileMetadata signalMetadata =
                new Ebms3MessagingWithSecurityProfileMetadata(signalMessaging, new SecurityProfileMetadata());

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(expectedConfiguration);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.hasMessagingHeader(soapEnvelope)).thenReturn(true, false);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(signalMetadata);

        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw xml");
        interceptor.handleMessage(message);
        Assertions.assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        verify(exchange).put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, expectedConfiguration);
        verify(message).put(MESSAGING_WITH_SECURITY_PROFILE_METADATA, signalMetadata);

        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw xml");
        interceptor.handleMessage(message);
        Assertions.assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        verify(securityProfileProvider, never()).determineSecurityProfile(any());
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void handleMessage_throwsFault_whenIncomingProfileDetectionIsDisabledAndExchangeConfigurationMissing() throws Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(null);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.hasMessagingHeader(soapEnvelope)).thenReturn(false);

        Fault fault = Assertions.assertThrows(Fault.class, () -> interceptor.handleMessage(message));

        Assertions.assertTrue(fault.getCause().getMessage().contains("No valid security configuration found"));
        verify(exchange).get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void handleMessage_throwsFault_whenSoapEnvelopeCannotBeParsed() throws Exception {
        IllegalStateException parseFailure = new IllegalStateException("parse failed");
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw xml");
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenThrow(parseFailure);

        Fault fault = Assertions.assertThrows(Fault.class, () -> interceptor.handleMessage(message));

        Assertions.assertTrue(fault.getCause().getMessage().contains("Could not parse Soap Envelope"));
        Assertions.assertSame(parseFailure, fault.getCause().getCause());
        Assertions.assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        verify(soapService).getSoapEnvelope(message, SOAP_ENVELOPE_BYTES);
        verify(securityProfileProvider, never()).determineSecurityProfile(any());
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void handleMessage_throwsFault_whenSecurityProfileCannotBeDetermined() throws Exception {
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(new Ebms3Messaging(), securityProfileMetadata);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.hasMessagingHeader(soapEnvelope)).thenReturn(true);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(null);

        Fault fault = Assertions.assertThrows(Fault.class, () -> interceptor.handleMessage(message));

        Assertions.assertTrue(fault.getCause().getMessage().contains("No valid security configuration found"));
        verify(securityProfileProvider).determineSecurityProfile(securityProfileMetadata);
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void handleMessage_resolvesIncomingProfile_forPullUserMessageEvenWhenIncomingProfileDetectionIsDisabled() throws Exception {
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3Messaging pullMessaging = new Ebms3Messaging();
        pullMessaging.setUserMessage(new Ebms3UserMessage());
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(pullMessaging, securityProfileMetadata);
        SecurityProfile securityProfile = new SecurityProfile("eddsa", "EdDSA", 1);
        SecurityProfileConfiguration expectedConfiguration = securityProfileConfiguration("eddsa");

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(securityProfileConfiguration("rsa_bst"));
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.hasMessagingHeader(soapEnvelope)).thenReturn(true);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(securityProfile);
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("eddsa")).thenReturn(expectedConfiguration);

        interceptor.handleMessage(message);

        verify(exchange).put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, expectedConfiguration);
        verify(message).put(MESSAGING_WITH_SECURITY_PROFILE_METADATA, metadata);
        Assertions.assertEquals("<soap/>", SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        verify(securityProfileProvider).determineSecurityProfile(securityProfileMetadata);
        verify(securityProfileProvider).getSecurityProfileConfigurationWithRSAAsDefault("eddsa");
    }

    @Test
    void handleMessage_throwsFault_whenDetectedProfileHasNoConfiguration() throws Exception {
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(new Ebms3Messaging(), securityProfileMetadata);
        SecurityProfile securityProfile = new SecurityProfile("eddsa", "EdDSA", 1);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.hasMessagingHeader(soapEnvelope)).thenReturn(true);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(securityProfile);
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("eddsa")).thenReturn(null);

        Fault fault = Assertions.assertThrows(Fault.class, () -> interceptor.handleMessage(message));

        Assertions.assertTrue(fault.getCause().getMessage().contains("No valid security configuration found"));
        verify(securityProfileProvider).getSecurityProfileConfigurationWithRSAAsDefault("eddsa");
    }

    private SecurityProfileConfiguration securityProfileConfiguration(String securityProfileCode) {
        return new SecurityProfileConfiguration()
                .securityProfile(new SecurityProfile(securityProfileCode, securityProfileCode, 1));
    }
}
