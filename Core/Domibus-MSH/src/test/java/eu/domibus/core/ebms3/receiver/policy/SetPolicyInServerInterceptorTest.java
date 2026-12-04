package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.*;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.receiver.interceptor.HeaderLoggingInterceptor;
import eu.domibus.core.ebms3.receiver.leg.LegConfigurationExtractor;
import eu.domibus.core.ebms3.receiver.leg.ServerInMessageLegConfigurationFactory;
import eu.domibus.core.message.SoapEnvelopeValidator;
import eu.domibus.core.message.SoapService;
import eu.domibus.core.message.TestMessageValidator;
import eu.domibus.core.message.UserMessageErrorCreator;
import eu.domibus.core.payload.PayloadIdValidator;
import eu.domibus.core.property.DomibusVersionService;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.interceptor.InterceptorChain;
import org.apache.cxf.message.MessageImpl;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 5.2.1
 */
@ExtendWith(MockitoExtension.class)
public class SetPolicyInServerInterceptorTest {

    @InjectMocks
    SetPolicyInServerInterceptor setPolicyInServerInterceptor;

    @Mock
    ServerInMessageLegConfigurationFactory serverInMessageLegConfigurationFactory;
    @Mock
    TestMessageValidator testMessageValidator;
    @Mock
    Ebms3Converter ebms3Converter;
    @Mock
    UserMessageErrorCreator userMessageErrorCreator;
    @Mock
    SecurityProfileProviderImpl securityProfileProvider;
    @Mock
    DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    DomainContextProvider domainContextProvider;
    @Mock
    SecurityProfileHelper securityProfileHelper;
    @Mock
    HeaderLoggingInterceptor headerLoggingInterceptor;
    @Mock
    WSS4JInInterceptor wss4JInInterceptor;
    @Mock
    SoapUtil soapUtil;
    @Mock
    SoapEnvelopeValidator soapEnvelopeValidator;
    @Mock
    SoapService soapService;
    @Mock
    DomibusVersionService domibusVersionService;
    @Mock
    SignaturePartsValidator signaturePartsValidator;
    @Mock
    EncryptionPartsValidator encryptionPartsValidator;
    @Mock
    PayloadIdValidator payloadIdValidator;

    @Mock
    VerifiedSecurityPartsValidator verifiedSecurityPartsValidator;

    @BeforeEach
    public void setUp() {
        ReflectionTestUtils.setField(setPolicyInServerInterceptor, "soapService", soapService);
        ReflectionTestUtils.setField(setPolicyInServerInterceptor, "domibusVersionService", domibusVersionService);
    }

    @Test
    public void testValidatePayloadIds_HappyFlow() throws EbMS3Exception {
        Ebms3Messaging ebms3Messaging = createMessaging("cid:message", "cid:attachment");
        setPolicyInServerInterceptor.validatePayloadIds(ebms3Messaging);

        Mockito.verify(payloadIdValidator, Mockito.times(2)).validatePayloadId(any(), any(), any());
    }

    @Test
    public void testValidatePayloadIds_InvalidPathSeparator() throws EbMS3Exception {
        Ebms3Messaging ebms3Messaging = createMessaging("cid:path/traversal");
        Mockito.doThrow(EbMS3Exception.class).when(payloadIdValidator).validatePayloadId("cid:path/traversal", "messageId", MSHRole.RECEIVING);

        Assertions.assertThrows(EbMS3Exception.class, () -> setPolicyInServerInterceptor.validatePayloadIds(ebms3Messaging));
    }

    @Test
    public void testValidatePayloadIds_InvalidDotDot() throws EbMS3Exception {
        Ebms3Messaging ebms3Messaging = createMessaging("cid:../traversal");
        Mockito.doThrow(EbMS3Exception.class).when(payloadIdValidator).validatePayloadId("cid:../traversal", "messageId", MSHRole.RECEIVING);

        Assertions.assertThrows(EbMS3Exception.class, () -> setPolicyInServerInterceptor.validatePayloadIds(ebms3Messaging));
    }

    @Test
    public void testHandleMessage_InvalidPayloadId() throws Exception {
        Ebms3MessagingWithSecurityProfileMetadata metadata = Mockito.mock(Ebms3MessagingWithSecurityProfileMetadata.class);
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        Ebms3Messaging ebms3Messaging = createMessaging("cid:../traversal");

        when(soapService.getSoapEnvelope(soapMessage)).thenReturn(null);
        when(soapService.getMessageWithSecurityProfileMetadata(any())).thenReturn(metadata);
        when(metadata.getEbms3Messaging()).thenReturn(ebms3Messaging);
        Mockito.doThrow(EbMS3Exception.class).when(payloadIdValidator).validatePayloadId("cid:../traversal", "messageId", MSHRole.RECEIVING);

        Fault fault = Assertions.assertThrows(Fault.class, () -> setPolicyInServerInterceptor.handleMessage(soapMessage));
        Assertions.assertTrue(fault.getCause() instanceof EbMS3Exception);
    }

    @Test
    public void testHandleMessage_InvalidPayloadId_ValidationDisabled() throws Exception {
        Ebms3MessagingWithSecurityProfileMetadata metadata = Mockito.mock(Ebms3MessagingWithSecurityProfileMetadata.class);
        InterceptorChain interceptorChain = Mockito.mock(InterceptorChain.class);
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        soapMessage.setInterceptorChain(interceptorChain);
        soapMessage.setExchange(new org.apache.cxf.message.ExchangeImpl());
        Ebms3Messaging ebms3Messaging = createMessaging("cid:../traversal");

        when(soapService.getSoapEnvelope(soapMessage)).thenReturn(null);
        when(soapService.getMessageWithSecurityProfileMetadata(any())).thenReturn(metadata);
        when(metadata.getEbms3Messaging()).thenReturn(ebms3Messaging);

        // This will now throw DomibusCoreException because we don't mock the extractor and validation is bypassed (mock does nothing)
        Fault fault = Assertions.assertThrows(Fault.class, () -> setPolicyInServerInterceptor.handleMessage(soapMessage));
        Assertions.assertTrue(fault.getCause() instanceof EbMS3Exception);
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, ((EbMS3Exception) fault.getCause()).getEbMS3ErrorCode());

        Mockito.verify(payloadIdValidator).validatePayloadId("cid:../traversal", "messageId", MSHRole.RECEIVING);
    }

    /**
     * The checks made before WSS4J only reject malformed messages early: for a message that passes them, the interceptor
     * schedules the validation of the parts WSS4J will have verified and decrypted.
     */
    @Test
    public void testHandleMessage_schedulesTheVerifiedSecurityPartsValidation() throws Exception {
        Ebms3MessagingWithSecurityProfileMetadata metadata = Mockito.mock(Ebms3MessagingWithSecurityProfileMetadata.class);
        InterceptorChain interceptorChain = Mockito.mock(InterceptorChain.class);
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        soapMessage.setInterceptorChain(interceptorChain);
        soapMessage.setExchange(new org.apache.cxf.message.ExchangeImpl());
        soapMessage.setContent(InputStream.class, new ByteArrayInputStream("<soap/>".getBytes(StandardCharsets.UTF_8)));
        Ebms3Messaging ebms3Messaging = createMessaging("cid:message");
        LegConfigurationExtractor legConfigurationExtractor = Mockito.mock(LegConfigurationExtractor.class);
        SecurityProfile securityProfile = Mockito.mock(SecurityProfile.class);
        SecurityProfileConfiguration securityProfileConfiguration = new SecurityProfileConfiguration();

        when(soapService.getSoapEnvelope(soapMessage)).thenReturn(null);
        when(soapService.getMessageWithSecurityProfileMetadata(any())).thenReturn(metadata);
        when(metadata.getEbms3Messaging()).thenReturn(ebms3Messaging);
        when(serverInMessageLegConfigurationFactory.getConfigurationExtractor(soapMessage, ebms3Messaging)).thenReturn(legConfigurationExtractor);
        when(securityProfileProvider.determineSecurityProfile(any())).thenReturn(securityProfile);
        when(securityProfile.getCode()).thenReturn("RSA");
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("RSA")).thenReturn(securityProfileConfiguration);

        setPolicyInServerInterceptor.handleMessage(soapMessage);

        Mockito.verify(interceptorChain).add(wss4JInInterceptor);
        Mockito.verify(interceptorChain).add(isA(VerifiedSecurityPartsInterceptor.class));
    }

    private Ebms3Messaging createMessaging(String... hrefs) {
        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        Ebms3UserMessage userMessage = new Ebms3UserMessage();
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId("messageId");
        userMessage.setMessageInfo(messageInfo);
        Ebms3PayloadInfo payloadInfo = new Ebms3PayloadInfo();
        for (String href : hrefs) {
            Ebms3PartInfo partInfo = new Ebms3PartInfo();
            partInfo.setHref(href);
            payloadInfo.getPartInfo().add(partInfo);
        }
        userMessage.setPayloadInfo(payloadInfo);
        ebms3Messaging.setUserMessage(userMessage);
        return ebms3Messaging;
    }
}
