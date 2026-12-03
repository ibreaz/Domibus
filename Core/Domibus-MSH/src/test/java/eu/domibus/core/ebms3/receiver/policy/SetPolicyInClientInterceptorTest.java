package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.message.SoapService;
import eu.domibus.core.util.SoapUtil;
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
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.Element;

import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    private SoapUtil soapUtil;
    @Mock
    private VerifiedSecurityPartsValidator verifiedSecurityPartsValidator;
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

    @AfterEach
    void clearRawMessageContext() {
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.remove();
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

    /**
     * The security profile cannot be determined from a response that could not be read.
     */
    @Test
    void getSecurityProfileConfiguration_throwsFault_whenSoapEnvelopeCouldNotBeParsed() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        Element noSoapEnvelope = null;

        Fault fault = Assertions.assertThrows(Fault.class,
                () -> ReflectionTestUtils.invokeMethod(interceptor, "getSecurityProfileConfiguration", message, noSoapEnvelope, false));

        Assertions.assertTrue(fault.getCause().getMessage().contains("Could not parse Soap Envelope"));
        verifyNoInteractions(soapService);
        verify(securityProfileProvider, never()).determineSecurityProfile(any());
        verify(securityProfileProvider, never()).getSecurityProfileConfigurationWithRSAAsDefault(any());
    }

    @Test
    void getSecurityProfileConfiguration_throwsFault_whenSecurityProfileCannotBeDetermined() throws Exception {
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(null, securityProfileMetadata);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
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
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(securityProfile);
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("eddsa")).thenReturn(null);

        Fault fault = Assertions.assertThrows(Fault.class, this::invokeGetSecurityProfileConfiguration);

        Assertions.assertTrue(fault.getCause().getMessage().contains("No valid security configuration found"));
        verify(securityProfileProvider).getSecurityProfileConfigurationWithRSAAsDefault("eddsa");
    }

    /**
     * An ebMS error without WS-Security has no security header to determine a security profile from: the profile of
     * the outgoing message is used, even when the profile of a response is normally determined from the response.
     */
    @Test
    void getSecurityProfileConfiguration_returnsExchangeConfiguration_forAnUnsecuredErrorSignal() {
        SecurityProfileConfiguration expectedConfiguration = securityProfileConfiguration("rsa");
        when(message.getExchange()).thenReturn(exchange);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(expectedConfiguration);

        SecurityProfileConfiguration result = ReflectionTestUtils.invokeMethod(interceptor, "getSecurityProfileConfiguration", message, soapEnvelope, true);

        Assertions.assertSame(expectedConfiguration, result);
        verify(securityProfileProvider, never()).determineSecurityProfile(any());
    }

    private SecurityProfileConfiguration invokeGetSecurityProfileConfiguration() {
        return ReflectionTestUtils.invokeMethod(interceptor, "getSecurityProfileConfiguration", message, soapEnvelope, false);
    }

    private SecurityProfileConfiguration securityProfileConfiguration(String securityProfileCode) {
        return new SecurityProfileConfiguration()
                .securityProfile(new SecurityProfile(securityProfileCode, securityProfileCode, 1));
    }

    /**
     * The pre-validation only rejects malformed responses early: the interceptor also schedules, after WSS4J, the
     * validation of the parts WSS4J will have verified and decrypted.
     */
    @Test
    void handleMessage_schedulesTheVerifiedSecurityPartsValidationAfterWss4j() throws Exception {
        SecurityProfileConfiguration configuration = new SecurityProfileConfiguration();
        InterceptorChain interceptorChain = mock(InterceptorChain.class);
        when(soapService.getSoapEnvelopeBytes(message)).thenReturn(SOAP_ENVELOPE_BYTES);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(message.getExchange()).thenReturn(exchange);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(configuration);
        when(exchange.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn("pmodeKey");
        when(message.getInterceptorChain()).thenReturn(interceptorChain);

        interceptor.handleMessage(message);

        InOrder inOrder = inOrder(interceptorChain);
        inOrder.verify(interceptorChain).add(wss4JInInterceptor);
        inOrder.verify(interceptorChain).add(isA(VerifiedSecurityPartsInterceptor.class));
    }

    /**
     * An ebMS error does not have to be signed: for a response that is an error without WS-Security, WSS4J is given a
     * configuration that requires no security. The validation after WSS4J is still scheduled, with the security profile
     * of the exchange, so that it confirms on the processed message that only an error went through unsigned.
     */
    @Test
    void handleMessage_requiresNoSecurityOfAResponseThatIsAnUnsecuredErrorSignal() throws Exception {
        InterceptorChain interceptorChain = mockExchangeAndChain();
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.isUnsecuredErrorSignal(soapEnvelope)).thenReturn(true);
        when(securityProfileHelper.getIncomingSecurityConfigurationForUnsecuredMessageAsMap()).thenReturn(Collections.singletonMap("action", "NoSecurity"));

        interceptor.handleMessage(message);

        verify(message).put("action", "NoSecurity");
        verify(securityProfileHelper, never()).getIncomingSecurityConfigurationAsMap(any(), anyBoolean());
        InOrder inOrder = inOrder(interceptorChain);
        inOrder.verify(interceptorChain).add(wss4JInInterceptor);
        inOrder.verify(interceptorChain).add(isA(VerifiedSecurityPartsInterceptor.class));
    }

    @Test
    void handleMessage_requiresTheSecurityOfTheProfileOfAnyOtherResponse() throws Exception {
        mockExchangeAndChain();
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.isUnsecuredErrorSignal(soapEnvelope)).thenReturn(false);
        when(securityProfileHelper.getIncomingSecurityConfigurationAsMap(any(), anyBoolean())).thenReturn(Collections.singletonMap("action", "Signature"));

        interceptor.handleMessage(message);

        verify(message).put("action", "Signature");
        verify(securityProfileHelper, never()).getIncomingSecurityConfigurationForUnsecuredMessageAsMap();
    }

    /**
     * The envelope of the response is parsed once, however many things are read from it: whether the response is an
     * error without WS-Security, and whether it carries a pulled user message.
     */
    @Test
    void handleMessage_parsesTheEnvelopeOfTheResponseOnce() throws Exception {
        mockExchangeAndChain();
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.isUnsecuredErrorSignal(soapEnvelope)).thenReturn(false);
        when(securityProfileHelper.getIncomingSecurityConfigurationAsMap(any(), anyBoolean())).thenReturn(Collections.singletonMap("action", "Signature"));

        interceptor.handleMessage(message);

        verify(soapService, times(1)).getSoapEnvelope(message, SOAP_ENVELOPE_BYTES);
        verify(soapService).isUnsecuredErrorSignal(soapEnvelope);
        verify(soapService).getMessageWithSecurityProfileMetadata(soapEnvelope);
    }

    /**
     * The same holds when the security profile is determined from the response, which reads the envelope once more.
     */
    @Test
    void handleMessage_parsesTheEnvelopeOfTheResponseOnce_whenTheSecurityProfileIsDeterminedFromIt() throws Exception {
        mockExchangeAndChain();
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        SecurityProfileMetadata securityProfileMetadata = new SecurityProfileMetadata();
        Ebms3MessagingWithSecurityProfileMetadata metadata =
                new Ebms3MessagingWithSecurityProfileMetadata(null, securityProfileMetadata);
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenReturn(soapEnvelope);
        when(soapService.isUnsecuredErrorSignal(soapEnvelope)).thenReturn(false);
        when(soapService.getMessageWithSecurityProfileMetadata(soapEnvelope)).thenReturn(metadata);
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(new SecurityProfile("eddsa", "EdDSA", 1));
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("eddsa")).thenReturn(securityProfileConfiguration("eddsa"));
        when(securityProfileHelper.getIncomingSecurityConfigurationAsMap(any(), anyBoolean())).thenReturn(Collections.singletonMap("action", "Signature"));

        interceptor.handleMessage(message);

        verify(soapService, times(1)).getSoapEnvelope(message, SOAP_ENVELOPE_BYTES);
    }

    /**
     * A response that cannot be read is not rejected when it is parsed: the content of the message is left as it was
     * for the regular processing, which reports it.
     */
    @Test
    void parseSoapEnvelope_returnsNoEnvelopeAndLeavesTheMessageAsItWas_whenTheResponseCannotBeRead() throws Exception {
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenThrow(new IllegalStateException("parse failed"));

        Element result = interceptor.parseSoapEnvelope(message, SOAP_ENVELOPE_BYTES);

        Assertions.assertNull(result);
        verify(message).removeContent(XMLStreamReader.class);
        verify(message).setContent(eq(InputStream.class), isA(ByteArrayInputStream.class));
    }

    /**
     * A response that could not be read is not accepted without security.
     */
    @Test
    void isUnsecuredErrorSignal_isFalse_whenTheResponseCouldNotBeRead() {
        boolean result = interceptor.isUnsecuredErrorSignal(null);

        Assertions.assertFalse(result);
        verifyNoInteractions(soapService);
    }

    /**
     * A response with, for instance, two ebMS headers is not accepted without security.
     */
    @Test
    void isUnsecuredErrorSignal_isFalse_whenTheHeadersOfTheEnvelopeAreNotValid() throws Exception {
        when(soapService.isUnsecuredErrorSignal(soapEnvelope)).thenThrow(EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0009)
                .message("The SOAP envelope contains more than one eb:Messaging element")
                .build());

        boolean result = interceptor.isUnsecuredErrorSignal(soapEnvelope);

        Assertions.assertFalse(result);
    }

    /**
     * A response that cannot be read goes through the regular processing: the security of the profile is required of
     * it, it is parsed once, and no raw envelope of an earlier response is left behind for it.
     */
    @Test
    void handleMessage_requiresTheSecurityOfTheProfileOfAResponseThatCannotBeRead() throws Exception {
        mockExchangeAndChain();
        when(soapService.getSoapEnvelope(message, SOAP_ENVELOPE_BYTES)).thenThrow(new IllegalStateException("parse failed"));
        when(securityProfileHelper.getIncomingSecurityConfigurationAsMap(any(), anyBoolean())).thenReturn(Collections.singletonMap("action", "Signature"));
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("raw envelope of an earlier response");

        interceptor.handleMessage(message);

        verify(message).put("action", "Signature");
        verify(securityProfileHelper, never()).getIncomingSecurityConfigurationForUnsecuredMessageAsMap();
        verify(soapService, times(1)).getSoapEnvelope(message, SOAP_ENVELOPE_BYTES);
        Assertions.assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
    }

    private InterceptorChain mockExchangeAndChain() throws Exception {
        InterceptorChain interceptorChain = mock(InterceptorChain.class);
        when(soapService.getSoapEnvelopeBytes(message)).thenReturn(SOAP_ENVELOPE_BYTES);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(message.getExchange()).thenReturn(exchange);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(new SecurityProfileConfiguration());
        when(exchange.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn("pmodeKey");
        when(message.getInterceptorChain()).thenReturn(interceptorChain);
        return interceptorChain;
    }
}
