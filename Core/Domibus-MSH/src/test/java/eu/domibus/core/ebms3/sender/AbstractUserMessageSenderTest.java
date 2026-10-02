package eu.domibus.core.ebms3.sender;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.message.SignalMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.UserMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.ChainCertificateInvalidException;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTO;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.neethi.Policy;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.xml.soap.SOAPMessage;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AbstractUserMessageSenderTest {

    UserMessageSender abstractUserMessageSender;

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
    protected PartInfoDao partInfoDao;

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

    @BeforeEach
    public void setUp() {
        // UserMessageSender has a mandatory constructor argument (PartInfoDao); when Mockito
        // performs constructor injection it skips field injection entirely, leaving all the
        // parent's @Autowired collaborators null. Wire them explicitly instead.
        abstractUserMessageSender = new UserMessageSender(partInfoDao);
        ReflectionTestUtils.setField(abstractUserMessageSender, "userMessageSoapEnvelopeSpiDelegate", userMessageSoapEnvelopeSpiDelegate);
        ReflectionTestUtils.setField(abstractUserMessageSender, "pModeProvider", pModeProvider);
        ReflectionTestUtils.setField(abstractUserMessageSender, "pModeService", pModeService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(abstractUserMessageSender, "soapUtil", soapUtil);
        ReflectionTestUtils.setField(abstractUserMessageSender, "mshDispatcher", mshDispatcher);
        ReflectionTestUtils.setField(abstractUserMessageSender, "messageBuilder", messageBuilder);
        ReflectionTestUtils.setField(abstractUserMessageSender, "reliabilityChecker", reliabilityChecker);
        ReflectionTestUtils.setField(abstractUserMessageSender, "responseHandler", responseHandler);
        ReflectionTestUtils.setField(abstractUserMessageSender, "messageExchangeService", messageExchangeService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "policyService", policyService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "reliabilityService", reliabilityService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "errorLogService", errorLogService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "userMessageServiceHelper", userMessageServiceHelper);
        ReflectionTestUtils.setField(abstractUserMessageSender, "smartRetryService", smartRetryService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "signalMessageSoapEnvelopeSpiDelegate", signalMessageSoapEnvelopeSpiDelegate);
        ReflectionTestUtils.setField(abstractUserMessageSender, "securityProfileProvider", securityProfileProvider);
    }

    @Test
    public void testSendMessage_ChainCertificateInvalid_Exception(@Mock final Messaging messaging,
            @Mock final UserMessage userMessage,
            @Mock final UserMessageLog userMessageLog,
            @Mock final LegConfiguration legConfiguration,
            @Mock final Security security,
            @Mock final Party senderParty,
            @Mock final Party receiverParty,
            @Mock SOAPMessage response,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws Exception {
        final String chainExceptionMessage = "certificate invalid";
        final ChainCertificateInvalidException chainCertificateInvalidException = new ChainCertificateInvalidException(DomibusCoreErrorCode.DOM_001, chainExceptionMessage);
        final ReliabilityChecker.CheckResult reliabilityCheckSuccessful = ReliabilityChecker.CheckResult.SEND_FAIL;
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(messageExchangeConfiguration);
        when(pModeProvider.getLegConfigurationByName("pushTestLeg")).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName("blue_gw")).thenReturn(senderParty);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(receiverParty);
        when(receiverParty.getName()).thenReturn(receiverName);
        when(securityProfileProvider.getSecurityProfileConfigurationForSending(legConfiguration, receiverParty)).thenReturn(securityProfileConfiguration);
        when(securityProfileConfiguration.getSecurityProfile()).thenReturn(new SecurityProfile(SecurityProfile.RSA, "RSA", 1));
        doThrow(chainCertificateInvalidException).when(messageExchangeService).verifyReceiverCertificate(securityProfileConfiguration, legConfiguration, receiverName);

        //tested method
        abstractUserMessageSender.sendMessage(userMessage, userMessageLog);
        ArgumentCaptor<ReliabilityDTO> reliabilityDTOArgumentCaptor = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliabilityDTOArgumentCaptor.capture());
        Assertions.assertEquals(reliabilityCheckSuccessful, reliabilityDTOArgumentCaptor.getValue().getReliabilityCheck());
        verify(errorLogService).createErrorLog(messageId, ErrorCode.EBMS_0004, chainCertificateInvalidException.getMessage(), MSHRole.SENDING, userMessage);
    }

    @Test
    public void testSendMessage_MissingSecurityProfile_PreservesMappedErrorAndCause(
            @Mock UserMessage userMessage, @Mock UserMessageLog userMessageLog,
            @Mock LegConfiguration legConfiguration, @Mock Party senderParty,
            @Mock Party receiverParty) throws Exception {
        final NullPointerException missingConfiguration = new NullPointerException(
                "Security Profile configuration was not found for security profile: missing-profile");
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null))
                .thenReturn(messageExchangeConfiguration);
        when(pModeProvider.getLegConfigurationByName("pushTestLeg")).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName("blue_gw")).thenReturn(senderParty);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(receiverParty);
        when(securityProfileProvider.getSecurityProfileConfigurationForSending(legConfiguration, receiverParty))
                .thenThrow(missingConfiguration);

        abstractUserMessageSender.sendMessage(userMessage, userMessageLog);

        final ArgumentCaptor<EbMS3Exception> errorCaptor = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(errorCaptor.capture(), same(userMessage));
        final EbMS3Exception error = errorCaptor.getValue();
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, error.getEbMS3ErrorCode());
        Assertions.assertEquals("No security configuration found", error.getMessage());
        Assertions.assertSame(missingConfiguration, error.getCause());
        final ArgumentCaptor<ReliabilityDTO> reliabilityCaptor = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliabilityCaptor.capture());
        Assertions.assertEquals(ReliabilityChecker.CheckResult.SEND_FAIL, reliabilityCaptor.getValue().getReliabilityCheck());
        Assertions.assertSame(error, reliabilityCaptor.getValue().getThrowable());
        verifyNoInteractions(mshDispatcher, messageExchangeService);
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
        UserMessageSender spySender = spy(abstractUserMessageSender);
        doReturn(DomibusLoggerFactory.getLogger(AbstractUserMessageSenderTest.class)).when(spySender).getLog();
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(messageExchangeConfiguration);
        when(pModeProvider.getLegConfigurationByName("pushTestLeg")).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName("blue_gw")).thenReturn(senderParty);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(receiverParty);
        when(receiverParty.getName()).thenReturn(receiverName);
        when(senderParty.getName()).thenReturn(senderName);
        when(securityProfileProvider.getSecurityProfileConfigurationForSending(legConfiguration, receiverParty)).thenReturn(securityProfileConfiguration);
        when(securityProfileConfiguration.getSecurityProfile()).thenReturn(new SecurityProfile(SecurityProfile.RSA, "RSA", 1));
        doReturn(soapMessage).when(spySender).createSOAPMessage(userMessage, legConfiguration);
        when(userMessageSoapEnvelopeSpiDelegate.beforeSigningAndEncryption(soapMessage)).thenReturn(soapMessage);
        when(userMessageServiceHelper.getFinalRecipientValue(userMessage)).thenReturn(finalRecipient);
        when(pModeService.getReceiverPartyEndpoint(receiverParty.getName(), receiverParty.getEndpoint(), finalRecipient, null)).thenReturn(receiverURL);
        when(mshDispatcher.dispatch(soapMessage, receiverURL, false, securityProfileConfiguration, legConfiguration, pModeKey)).thenThrow(new OutOfMemoryError(attemptError));

        //tested method
        spySender.sendMessage(userMessage, userMessageLog);

        ArgumentCaptor<ReliabilityDTO> reliabilityCaptor = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliabilityCaptor.capture());
        Assertions.assertEquals(reliabilityCheckSuccessful, reliabilityCaptor.getValue().getReliabilityCheck());
    }
}
