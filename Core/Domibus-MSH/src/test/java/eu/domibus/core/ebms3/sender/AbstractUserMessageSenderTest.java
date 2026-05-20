package eu.domibus.core.ebms3.sender;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.message.SignalMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.UserMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.ChainCertificateInvalidException;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTO;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.neethi.Policy;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.SOAPMessage;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Catalin Enache
 * @since 4.1
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AbstractUserMessageSenderTest {

    @InjectMocks
    AbstractUserMessageSender abstractUserMessageSender;

    @Mock
    protected UserMessageSoapEnvelopeSpiDelegate userMessageSoapEnvelopeSpiDelegate;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Mock
    protected PModeProvider pModeProvider;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    protected PModeService pModeService;

    @Mock
    protected MSHDispatcher mshDispatcher;

    @Mock
    protected EbMS3MessageBuilder messageBuilder;

    @Mock
    protected ReliabilityChecker reliabilityChecker;

    @Mock
    protected ResponseHandler responseHandler;

    @Mock
    protected MessageExchangeService messageExchangeService;

    @Mock
    protected PolicyService policyService;

    @Mock
    protected ReliabilityService reliabilityService;

    @Mock
    protected ErrorLogService errorLogService;

    @Mock
    SoapUtil soapUtil;

    @Mock
    protected UserMessageServiceHelper userMessageServiceHelper;

    @Mock
    MessageSenderService messageSenderService;

    @Mock
    SmartRetryService smartRetryService;

    @Mock
    eu.domibus.api.payload.PartInfoService partInfoService;

    @Mock
    protected SignalMessageSoapEnvelopeSpiDelegate signalMessageSoapEnvelopeSpiDelegate;

    private final String messageId = UUID.randomUUID().toString();

    private final String senderName = "domibus-blue";
    private final String receiverName = "domibus-red";
    private final MessageExchangeConfiguration messageExchangeConfiguration = new MessageExchangeConfiguration("", "blue_gw", "red_gw", "testService", "tc1Action",  "pushTestLeg");
    private final String pModeKey = messageExchangeConfiguration.getPmodeKey();

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSendMessage(@Mock Messaging messaging,
            @Mock UserMessage userMessage,
            @Mock UserMessageLog userMessageLog,
            @Mock LegConfiguration legConfiguration,
            @Mock Policy policy,
            @Mock Party senderParty,
            @Mock Party receiverParty,
            @Mock SOAPMessage soapMessage,
            @Mock SOAPMessage response,
            @Mock ResponseResult responseResult,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws Exception {

        final ReliabilityChecker.CheckResult reliabilityCheckSuccessful = ReliabilityChecker.CheckResult.SEND_FAIL;
        String messageId = "123";
        String finalRecipient = "0151:123";
        String receiverURL = "http://localhost";
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(abstractUserMessageSender.getLog()).thenReturn(DomibusLoggerFactory.getLogger(AbstractUserMessageSenderTest.class));
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(messageExchangeConfiguration);
        when(pModeProvider.getLegConfigurationByName("pushTestLeg")).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName("blue_gw")).thenReturn(senderParty);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(receiverParty);
        when(receiverParty.getName()).thenReturn(receiverName);
        when(senderParty.getName()).thenReturn(senderName);
        when(abstractUserMessageSender.createSOAPMessage(userMessage, legConfiguration)).thenReturn(soapMessage);
        when(userMessageServiceHelper.getFinalRecipientValue(userMessage)).thenReturn(finalRecipient);
        when(userMessageSoapEnvelopeSpiDelegate.beforeSigningAndEncryption(soapMessage)).thenReturn(soapMessage);
        when(pModeService.getReceiverPartyEndpoint(receiverName, receiverParty.getEndpoint(), finalRecipient, null)).thenReturn(receiverURL);
        when(mshDispatcher.dispatch(soapMessage, receiverURL, false, securityProfileConfiguration, legConfiguration, pModeKey)).thenReturn(response);
        when(responseHandler.verifyResponse(response, messageId)).thenReturn(responseResult);
        when(reliabilityChecker.check(soapMessage, response, responseResult, legConfiguration.getReliability())).thenReturn(reliabilityCheckSuccessful);

        //tested method
        abstractUserMessageSender.sendMessage(userMessage, userMessageLog);
        LegConfiguration legConfigurationActual;
        String receiverPartyNameActual;
        SecurityProfileConfiguration capturedSecurityProfileConfiguration = null;
//            Assertions.assertEquals(legConfiguration.getName(), legConfigurationActual.getName());


        String senderPartyNameActual;
//            Assertions.assertEquals(legConfiguration.getName(), legConfigurationActual.getName());

        ReliabilityDTO checkResultActual;

        verify(messageExchangeService).verifyReceiverCertificate(capturedSecurityProfileConfiguration = any(), legConfigurationActual = any(), receiverPartyNameActual = any());

        verify(messageExchangeService).verifySenderCertificate(capturedSecurityProfileConfiguration = any(), legConfigurationActual = any(), senderPartyNameActual = any());

        verify(reliabilityService).handleReliability(checkResultActual = any());
        Assertions.assertEquals(receiverName, receiverPartyNameActual);
        Assertions.assertEquals(senderName, senderPartyNameActual);
        Assertions.assertEquals(reliabilityCheckSuccessful, checkResultActual.getReliabilityCheck());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSendMessage_ChainCertificateInvalid_Exception(@Mock final Messaging messaging,
            @Mock final UserMessage userMessage,
            @Mock final UserMessageLog userMessageLog,
            @Mock final LegConfiguration legConfiguration,
            @Mock final Party senderParty,
            @Mock final Party receiverParty,
            @Mock SOAPMessage response,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws Exception {
        final String chainExceptionMessage = "certificate invalid";
        final ChainCertificateInvalidException chainCertificateInvalidException = new ChainCertificateInvalidException(DomibusCoreErrorCode.DOM_001, chainExceptionMessage);
        final ReliabilityChecker.CheckResult reliabilityCheckSuccessful = ReliabilityChecker.CheckResult.SEND_FAIL;
        when(abstractUserMessageSender.getLog()).thenReturn(DomibusLoggerFactory.getLogger(AbstractUserMessageSenderTest.class));
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(messageExchangeConfiguration);
        when(pModeProvider.getLegConfigurationByName("pushTestLeg")).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName("blue_gw")).thenReturn(senderParty);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(receiverParty);
        when(receiverParty.getName()).thenReturn(receiverName);
//        when(messageExchangeService.verifyReceiverCertificate(securityProfileConfiguration, legConfiguration, receiverParty.getName())).thenThrow(chainCertificateInvalidException);

        //tested method
        abstractUserMessageSender.sendMessage(userMessage, userMessageLog);
        ReliabilityDTO checkResultActual;
        verify(reliabilityService).handleReliability(checkResultActual = any());
        Assertions.assertEquals(reliabilityCheckSuccessful, checkResultActual.getReliabilityCheck());
        verify(errorLogService).createErrorLog(messageId, ErrorCode.EBMS_0004, chainCertificateInvalidException.getMessage(), MSHRole.SENDING, userMessage);
    }

    private UserMessage getUserMessage() {
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);

        PartyInfo partyInfo = getPartyInfo();
        userMessage.setPartyInfo(partyInfo);
        return userMessage;
    }

    private PartyInfo getPartyInfo() {
        PartyInfo partyInfo = new PartyInfo();
        To value = new To();
        value.setToPartyId(getPartyId());
        value.setToRole(getRole());
        partyInfo.setTo(value);
        return partyInfo;
    }

    private PartyRole getRole() {
        PartyRole partyRole = new PartyRole();
        partyRole.setEntityId(156L);
        partyRole.setValue("value");
        return partyRole;
    }

    private PartyId getPartyId() {
        PartyId partyId = new PartyId();
        partyId.setType("type");
        partyId.setValue("value");
        return partyId;
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void testSendMessage_DispatchError_Exception(final @Mock Messaging messaging,
            @Mock final UserMessage userMessage,
            @Mock final UserMessageLog userMessageLog,
            @Mock final LegConfiguration legConfiguration,
            @Mock final Policy policy,
            @Mock final Party senderParty,
            @Mock final Party receiverParty,
            @Mock final SOAPMessage soapMessage,
            @Mock SOAPMessage response,
            @Mock ResponseResult responseResult,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws Exception {

        final ReliabilityChecker.CheckResult reliabilityCheckSuccessful = ReliabilityChecker.CheckResult.SEND_FAIL;

        String attemptError = "OutOfMemory mock error occurred while dispatching messages";
        String finalRecipient = "0151:123";
        String receiverURL = "http://localhost";
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(abstractUserMessageSender.getLog()).thenReturn(DomibusLoggerFactory.getLogger(AbstractUserMessageSenderTest.class));
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(messageExchangeConfiguration);
        when(pModeProvider.getLegConfigurationByName("pushTestLeg")).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName("blue_gw")).thenReturn(senderParty);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(receiverParty);
        when(receiverParty.getName()).thenReturn(receiverName);
        when(senderParty.getName()).thenReturn(senderName);
        when(abstractUserMessageSender.createSOAPMessage(userMessage, legConfiguration)).thenReturn(soapMessage);
        when(userMessageSoapEnvelopeSpiDelegate.beforeSigningAndEncryption(soapMessage)).thenReturn(soapMessage);
        when(userMessageServiceHelper.getFinalRecipientValue(userMessage)).thenReturn(finalRecipient);
        when(pModeService.getReceiverPartyEndpoint(receiverParty.getName(), receiverParty.getEndpoint(), finalRecipient, null)).thenReturn(receiverURL);
        when(mshDispatcher.dispatch(soapMessage, receiverURL, false, securityProfileConfiguration, legConfiguration, pModeKey)).thenThrow(new OutOfMemoryError(attemptError));

        //tested method
        abstractUserMessageSender.sendMessage(userMessage, userMessageLog);
        ReliabilityDTO checkResultActual;
        verify(reliabilityService).handleReliability(checkResultActual = any());
        Assertions.assertEquals(reliabilityCheckSuccessful, checkResultActual.getReliabilityCheck());
    }
}
