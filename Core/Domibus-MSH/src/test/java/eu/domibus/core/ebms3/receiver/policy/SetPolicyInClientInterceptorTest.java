package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.message.SoapService;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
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

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
    private Element soapEnvelope;

    @InjectMocks
    private SetPolicyInClientInterceptor interceptor;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(interceptor, "soapService", soapService);
    }

    @Test
    void getSecurityProfileConfiguration_returnsExchangeConfiguration_whenIncomingProfileDetectionIsDisabled() {
        SecurityProfileConfiguration expectedConfiguration = securityProfileConfiguration("rsa");
        when(message.getExchange()).thenReturn(exchange);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(expectedConfiguration);

        SecurityProfileConfiguration result = invokeGetSecurityProfileConfiguration();

        Assertions.assertSame(expectedConfiguration, result);
        verify(exchange).get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
        verifyNoInteractions(soapService);
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void getSecurityProfileConfiguration_throwsFault_whenIncomingProfileDetectionIsDisabledAndExchangeConfigurationMissing() {
        when(message.getExchange()).thenReturn(exchange);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(null);

        Fault fault = Assertions.assertThrows(Fault.class, this::invokeGetSecurityProfileConfiguration);

        Assertions.assertTrue(fault.getCause().getMessage().contains("No valid security configuration found"));
        verify(exchange).get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
        verifyNoInteractions(soapService);
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void getSecurityProfileConfiguration_throwsFault_whenSoapEnvelopeCannotBeParsed() throws Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenThrow(new IllegalStateException("parse failed"));

        Fault fault = Assertions.assertThrows(Fault.class, this::invokeGetSecurityProfileConfiguration);

        Assertions.assertTrue(fault.getCause().getMessage().contains("Could not parse Soap Envelope"));
        verify(soapService).getSoapEnvelope(message, SOAP_ENVELOPE_BYTES);
        verify(securityProfileProvider, never()).determineSecurityProfile(any());
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void getSecurityProfileConfiguration_throwsFault_whenSecurityProfileCannotBeDetermined() throws Exception {
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(null, securityProfileMetadata);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(null);

        Fault fault = Assertions.assertThrows(Fault.class, this::invokeGetSecurityProfileConfiguration);

        Assertions.assertTrue(fault.getCause().getMessage().contains("No valid security configuration found"));
        verify(securityProfileProvider).determineSecurityProfile(securityProfileMetadata);
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void getSecurityProfileConfiguration_returnsDetectedConfiguration_whenSecurityProfileIsResolved() throws Exception {
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(null, securityProfileMetadata);
        SecurityProfile securityProfile = new SecurityProfile("eddsa", "EdDSA", 1);
        SecurityProfileConfiguration expectedConfiguration = securityProfileConfiguration("eddsa");

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(securityProfile);
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("eddsa")).thenReturn(expectedConfiguration);

        SecurityProfileConfiguration result = invokeGetSecurityProfileConfiguration();

        Assertions.assertSame(expectedConfiguration, result);
        verify(securityProfileProvider).determineSecurityProfile(securityProfileMetadata);
        verify(securityProfileProvider).getSecurityProfileConfigurationWithRSAAsDefault("eddsa");
    }

    @Test
    void getSecurityProfileConfiguration_throwsFault_whenDetectedProfileHasNoConfiguration() throws Exception {
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(null, securityProfileMetadata);
        SecurityProfile securityProfile = new SecurityProfile("eddsa", "EdDSA", 1);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(securityProfile);
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("eddsa")).thenReturn(null);

        Fault fault = Assertions.assertThrows(Fault.class, this::invokeGetSecurityProfileConfiguration);

        Assertions.assertTrue(fault.getCause().getMessage().contains("No valid security configuration found"));
        verify(securityProfileProvider).getSecurityProfileConfigurationWithRSAAsDefault("eddsa");
    }

    private SecurityProfileConfiguration invokeGetSecurityProfileConfiguration() {
        return ReflectionTestUtils.invokeMethod(interceptor, "getSecurityProfileConfiguration", message, SOAP_ENVELOPE_BYTES);
    }

    private SecurityProfileConfiguration securityProfileConfiguration(String securityProfileCode) {
        return new SecurityProfileConfiguration()
                .securityProfile(new SecurityProfile(securityProfileCode, securityProfileCode, 1));
    }
}
