package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.*;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.receiver.interceptor.HeaderLoggingInterceptor;
import eu.domibus.core.ebms3.receiver.leg.ServerInMessageLegConfigurationFactory;
import eu.domibus.core.message.SoapEnvelopeValidator;
import eu.domibus.core.message.SoapService;
import eu.domibus.core.property.DomibusVersionService;
import eu.domibus.core.message.TestMessageValidator;
import eu.domibus.core.message.UserMessageErrorCreator;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import mockit.Expectations;
import mockit.Injectable;
import mockit.Tested;
import mockit.integration.junit5.JMockitExtension;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.MessageImpl;
import org.apache.cxf.interceptor.Fault;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * @author idragusa
 * @since 5.2.1
 */
@ExtendWith(JMockitExtension.class)
public class SetPolicyInServerInterceptorTest {

    @Tested
    SetPolicyInServerInterceptor setPolicyInServerInterceptor;

    @Injectable
    ServerInMessageLegConfigurationFactory serverInMessageLegConfigurationFactory;
    @Injectable
    TestMessageValidator testMessageValidator;
    @Injectable
    Ebms3Converter ebms3Converter;
    @Injectable
    UserMessageErrorCreator userMessageErrorCreator;
    @Injectable
    SecurityProfileProviderImpl securityProfileProvider;
    @Injectable
    DomibusPropertyProvider domibusPropertyProvider;
    @Injectable
    DomainContextProvider domainContextProvider;
    @Injectable
    SecurityProfileHelper securityProfileHelper;
    @Injectable
    HeaderLoggingInterceptor headerLoggingInterceptor;
    @Injectable
    WSS4JInInterceptor wss4JInInterceptor;
    @Injectable
    SoapUtil soapUtil;
    @Injectable
    SoapEnvelopeValidator soapEnvelopeValidator;
    @Injectable
    SoapService soapService;
    @Injectable
    DomibusVersionService domibusVersionService;
    @Injectable
    SignaturePartsValidator signaturePartsValidator;
    @Injectable
    EncryptionPartsValidator encryptionPartsValidator;

    @Test
    public void testValidatePayloadIds_HappyFlow() throws EbMS3Exception {
        Ebms3Messaging ebms3Messaging = createMessaging("cid:message", "cid:attachment");
        setPolicyInServerInterceptor.validatePayloadIds(ebms3Messaging);
    }

    @Test
    public void testValidatePayloadIds_InvalidPathSeparator() {
        Ebms3Messaging ebms3Messaging = createMessaging("cid:message", "cid:path/traversal");

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () -> setPolicyInServerInterceptor.validatePayloadIds(ebms3Messaging));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        Assertions.assertTrue(exception.getMessage().contains("path separators"));
    }

    @Test
    public void testValidatePayloadIds_InvalidDotDot() {
        Ebms3Messaging ebms3Messaging = createMessaging("cid:message", "cid:../traversal");

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () -> setPolicyInServerInterceptor.validatePayloadIds(ebms3Messaging));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        Assertions.assertTrue(exception.getMessage().contains(".."));
    }

    @Test
    public void testHandleMessage_InvalidPayloadId(@Injectable Ebms3MessagingWithSecurityProfileMetadata metadata) throws Exception {
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        Ebms3Messaging ebms3Messaging = createMessaging("cid:../traversal");

        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE); result = true;
            soapService.getSoapEnvelope(soapMessage); result = null;
            soapService.getMessageWithSecurityProfileMetadata((org.w3c.dom.Element) any); result = metadata;
            metadata.getEbms3Messaging(); result = ebms3Messaging;
        }};

        Fault fault = Assertions.assertThrows(Fault.class, () -> setPolicyInServerInterceptor.handleMessage(soapMessage));
        Assertions.assertTrue(fault.getCause() instanceof EbMS3Exception);
        EbMS3Exception ebMS3Exception = (EbMS3Exception) fault.getCause();
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, ebMS3Exception.getEbMS3ErrorCode());
    }

    @Test
    public void testHandleMessage_InvalidPayloadId_ValidationDisabled(@Injectable Ebms3MessagingWithSecurityProfileMetadata metadata,
                                                                      @Injectable org.apache.cxf.interceptor.InterceptorChain interceptorChain) throws Exception {
        SoapMessage soapMessage = new SoapMessage(new MessageImpl());
        soapMessage.setInterceptorChain(interceptorChain);
        soapMessage.setExchange(new org.apache.cxf.message.ExchangeImpl());
        Ebms3Messaging ebms3Messaging = createMessaging("cid:../traversal");

        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ID_VALIDATION_ACTIVE); result = false;
            soapService.getSoapEnvelope(soapMessage); result = null;
            soapService.getMessageWithSecurityProfileMetadata((org.w3c.dom.Element) any); result = metadata;
            metadata.getEbms3Messaging(); result = ebms3Messaging;
        }};

        try {
            setPolicyInServerInterceptor.handleMessage(soapMessage);
        } catch (Exception e) {
            if (e instanceof Fault && e.getCause() instanceof EbMS3Exception) {
                EbMS3Exception ebMS3Exception = (EbMS3Exception) e.getCause();
                if (ebMS3Exception.getEbMS3ErrorCode() == ErrorCode.EbMS3ErrorCode.EBMS_0009) {
                    Assertions.fail("Validation should have been disabled!");
                }
            }
        }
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
