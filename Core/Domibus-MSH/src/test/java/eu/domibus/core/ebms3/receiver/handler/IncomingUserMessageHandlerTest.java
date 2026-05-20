package eu.domibus.core.ebms3.receiver.handler;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.common.ErrorResult;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.SoapElementsExtractorUtilImpl;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.ws.attachment.AttachmentCleanupService;
import eu.domibus.core.message.*;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.bind.JAXBException;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.transform.TransformerException;
import jakarta.xml.ws.WebServiceException;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class IncomingUserMessageHandlerTest {

    @InjectMocks
    IncomingUserMessageHandler incomingUserMessageHandler;

    @Mock
    TsidUtil tsidUtil;

    @Mock
    UserMessagePayloadService userMessagePayloadService;

    @Mock
    BackendNotificationService backendNotificationService;

    @Mock
    UserMessageHandlerService userMessageHandlerService;

    @Mock
    MessageUtil messageUtil;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    Ebms3Converter ebms3Converter;

    @Mock
    SOAPMessage soapRequestMessage;

    @Mock
    SOAPMessage soapResponseMessage;

    @Mock
    AttachmentCleanupService attachmentCleanupService;

    @Mock
    AuthorizationServiceImpl authorizationService;

    @Mock
    UserMessageValidatorSpiService userMessageValidatorSpiService;

    @Mock
    TestMessageValidator testMessageValidator;

    @Mock
    UserMessageErrorCreator userMessageErrorCreator;

    @Mock
    MshRoleDao mshRoleDao;

    @Mock
    MetricRegistry metricRegistry;

    @Mock
    SoapUtil soapUtil;

    @Mock
    SoapElementsExtractorUtilImpl soapElementsExtractorUtil;

    @Mock
    SecurityProfileService securityProfileService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    SecurityProfileProvider securityProfileProvider;

    /**
     * Happy flow unit testing with actual data
     */
    @Test
    @Disabled("EDELIVERY-16641")
    void testInvoke_tc1Process_HappyFlow(@Mock Ebms3MessagingWithSecurityProfileMetadata messaging,
            @Mock final UserMessage userMessage) throws Exception {
        final MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "testService1", "tc1Action", "pushTestcase1tc1Action");
        final String pmodeKey = exchangeConfig.getPmodeKey();
        when(soapRequestMessage.getProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pmodeKey);
//        when(userMessageHandlerService.handleNewUserMessage(withEqual(exchangeConfig), withEqual(ProcessingType.PUSH), withEqual(soapRequestMessage), withEqual(userMessage), null, null)).thenReturn(soapResponseMessage);

        incomingUserMessageHandler.processMessage(soapRequestMessage, messaging);
        verify(backendNotificationService, never()).notifyMessageReceivedFailure(eq(userMessage), any(ErrorResult.class), anyBoolean());
    }


    /**
     * Unit testing with actual data.
     */
    @Test
    @Disabled("EDELIVERY-16641")
    void testInvoke_ErrorInNotifyingIncomingMessage(@Mock final Ebms3MessagingWithSecurityProfileMetadata messaging,
            @Mock final UserMessage userMessage) throws EbMS3Exception, JAXBException, SOAPException, IOException, TransformerException {

        final MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "testService1", "tc1Action", "pushTestcase1tc1Action");
        final String pmodeKey = exchangeConfig.getPmodeKey();
        when(soapRequestMessage.getProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pmodeKey);
        when(userMessageHandlerService.handleNewUserMessage(any(), any(), any(), any(), null, null)).thenThrow(EbMS3ExceptionBuilder.getInstance().build());

        try {
            incomingUserMessageHandler.processMessage(soapRequestMessage, messaging);
            fail();
        } catch (WebServiceException e) {
            //OK
        }
    }
}
