package eu.domibus.core.ebms3.sender;

import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.message.SignalMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.UserMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.ChainCertificateInvalidException;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.jms.recovery.JmsPostCommitException;
import eu.domibus.core.jms.recovery.JmsRecoveryService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.SoapService;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTO;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.neethi.Policy;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.Element;

import jakarta.jms.JMSException;
import jakarta.xml.soap.SOAPEnvelope;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.soap.SOAPPart;
import java.util.UUID;
import java.util.function.Consumer;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;
import static eu.domibus.logging.DomibusMessageCode.*;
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
    protected JmsRecoveryService jmsRecoveryService;

    @Mock
    DomibusLogger domibusLogger;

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

    @Mock
    protected AuthorizationServiceImpl authorizationServiceImpl;

    @Mock
    protected SoapService soapService;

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
        ReflectionTestUtils.setField(abstractUserMessageSender, "jmsRecoveryService", jmsRecoveryService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "errorLogService", errorLogService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "userMessageServiceHelper", userMessageServiceHelper);
        ReflectionTestUtils.setField(abstractUserMessageSender, "smartRetryService", smartRetryService);
        ReflectionTestUtils.setField(abstractUserMessageSender, "signalMessageSoapEnvelopeSpiDelegate", signalMessageSoapEnvelopeSpiDelegate);
        ReflectionTestUtils.setField(abstractUserMessageSender, "securityProfileProvider", securityProfileProvider);
        ReflectionTestUtils.setField(abstractUserMessageSender, "authorizationServiceImpl", authorizationServiceImpl);
        ReflectionTestUtils.setField(abstractUserMessageSender, "soapService", soapService);
        doAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            return null;
        }).when(jmsRecoveryService).executeWithJmsRecovery(anyString(), any(Runnable.class), any());
    }

    @ParameterizedTest
    @EnumSource(value = ReliabilityChecker.CheckResult.class, names = "PULL_FAILED", mode = EnumSource.Mode.EXCLUDE)
    void everyPushReliabilityOutcomeUsesJmsRecovery(ReliabilityChecker.CheckResult outcome) throws Exception {
        UserMessage userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessageSender sender = prepareSender(userMessage, outcome);

        sender.sendMessage(userMessage, userMessageLog);

        verify(reliabilityChecker).check(eq(messageId), any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any());
        verify(jmsRecoveryService).executeWithJmsRecovery(eq(messageId), any(Runnable.class), any());
        ArgumentCaptor<ReliabilityDTO> reliability = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliability.capture());
        Assertions.assertEquals(outcome, reliability.getValue().getReliabilityCheck());
    }

    @ParameterizedTest
    @CsvSource({"OK, false", "OK, true", "SEND_FAIL, false", "WAITING_FOR_CALLBACK, false", "ABORT, false"})
    void postCommitJmsFailureStillLogsCommittedOutcome(ReliabilityChecker.CheckResult outcome, boolean testMessage) throws Exception {
        UserMessage userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessageSender sender = prepareSender(userMessage, outcome);
        when(userMessage.isTestMessage()).thenReturn(testMessage);
        JmsPostCommitException failure = new JmsPostCommitException(
                new SynchedLocalTransactionFailedException("Injected JMS commit failure", new JMSException("Broker unavailable")));
        doAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            Consumer<JmsPostCommitException> failureHandler = invocation.getArgument(2);
            failureHandler.accept(failure);
            return null;
        }).when(jmsRecoveryService).executeWithJmsRecovery(eq(messageId), any(Runnable.class), any());

        Assertions.assertDoesNotThrow(() -> sender.sendMessage(userMessage, userMessageLog));

        verify(reliabilityService).handleReliability(any(ReliabilityDTO.class));
        verify(domibusLogger).warn(anyString(), eq(messageId), same(failure));
        if (outcome == ReliabilityChecker.CheckResult.OK) {
            verify(domibusLogger).businessInfo(BUS_MESSAGE_RECEIPT_RECEIVED_SUCCESS, ProcessingType.PUSH);
            verify(domibusLogger).businessInfo(testMessage ? BUS_TEST_MESSAGE_SEND_SUCCESS : BUS_MESSAGE_SEND_SUCCESS,
                    ProcessingType.PUSH, senderName, receiverName);
            verify(domibusLogger, never()).businessInfo(testMessage ? BUS_MESSAGE_SEND_SUCCESS : BUS_TEST_MESSAGE_SEND_SUCCESS,
                    ProcessingType.PUSH, senderName, receiverName);
            verify(domibusLogger, never()).businessError(BUS_MESSAGE_RECEIPT_RECEIVED_FAILED, null, ProcessingType.PUSH);
        } else {
            verify(domibusLogger).businessError(BUS_MESSAGE_RECEIPT_RECEIVED_FAILED, null, ProcessingType.PUSH);
            verifyNoSuccessBusinessLogs();
        }
    }

    @ParameterizedTest
    @CsvSource({"OK, false", "OK, true", "SEND_FAIL, false", "SEND_FAIL, true"})
    void unhandledReliabilityFailuresPropagateWithoutBusinessOutcomeLogs(ReliabilityChecker.CheckResult outcome, boolean jmsCommitFailure) throws Exception {
        UserMessage userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessageSender sender = prepareSender(userMessage, outcome);
        RuntimeException failure = jmsCommitFailure
                ? new SynchedLocalTransactionFailedException("Unrecognized JMS commit failure", new JMSException("Broker unavailable"))
                : new DomibusCoreException("Reliability transaction failed");
        doThrow(failure).when(reliabilityService).handleReliability(any(ReliabilityDTO.class));

        Assertions.assertSame(failure, Assertions.assertThrows(RuntimeException.class,
                () -> sender.sendMessage(userMessage, userMessageLog)));

        verifyNoSuccessBusinessLogs();
        verify(domibusLogger, never()).businessError(BUS_MESSAGE_RECEIPT_RECEIVED_FAILED, null, ProcessingType.PUSH);
    }

    /**
     * The receipt returned on the back channel acknowledges the message only when it is signed by the party the message
     * was sent to: the sender of the response is authorized before the receipt is checked.
     */
    @Test
    void responseSenderIsAuthorizedBeforeTheReceiptIsChecked() throws Exception {
        UserMessage userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessageSender sender = prepareSender(userMessage, ReliabilityChecker.CheckResult.OK);

        sender.sendMessage(userMessage, userMessageLog);

        InOrder inOrder = inOrder(authorizationServiceImpl, reliabilityChecker);
        inOrder.verify(authorizationServiceImpl).authorizeSynchronousSignalSender(any(SOAPMessage.class), eq(userMessage), any());
        inOrder.verify(reliabilityChecker).check(eq(messageId), any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any());
    }

    /**
     * A response signed by another party, even a trusted one, does not acknowledge the message: the receipt is not
     * checked, the attempt fails and the reason is reported.
     */
    @Test
    void responseSignedByAnotherPartyFailsTheAttemptWithoutCheckingTheReceipt() throws Exception {
        UserMessage userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessageSender sender = prepareSender(userMessage, ReliabilityChecker.CheckResult.OK);
        EbMS3Exception notTheRecipient = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                .message("A0001:Authorization to access the targeted application refused")
                .build();
        doThrow(notTheRecipient).when(authorizationServiceImpl).authorizeSynchronousSignalSender(any(SOAPMessage.class), eq(userMessage), any());

        sender.sendMessage(userMessage, userMessageLog);

        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
        ArgumentCaptor<EbMS3Exception> reportedError = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(reportedError.capture(), eq(userMessage));
        Assertions.assertSame(notTheRecipient, reportedError.getValue(), "The rejection of the authorization is what gets reported for the attempt");
        ArgumentCaptor<ReliabilityDTO> reliability = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliability.capture());
        Assertions.assertEquals(ReliabilityChecker.CheckResult.SEND_FAIL, reliability.getValue().getReliabilityCheck());
    }

    /**
     * An ebMS error returned on the back channel and signed by another party, even a trusted one, is not the error of
     * the receiver: the sender of the response is authorized before the error is read, so what gets reported for the
     * attempt is the rejection of the authorization and not the error that the response carries.
     */
    @Test
    void errorSignedByAnotherPartyIsNotReportedAsTheErrorOfTheReceiver() throws Exception {
        UserMessage userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessageSender sender = prepareSender(userMessage, ReliabilityChecker.CheckResult.OK);
        EbMS3Exception errorOfTheResponse = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                .message("An error with severity failure, carried by the response")
                .build();
        when(responseHandler.verifyResponse(any(SOAPMessage.class), eq(messageId))).thenThrow(errorOfTheResponse);
        EbMS3Exception notTheRecipient = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                .message("A0001:Authorization to access the targeted application refused")
                .build();
        doThrow(notTheRecipient).when(authorizationServiceImpl).authorizeSynchronousSignalSender(any(SOAPMessage.class), eq(userMessage), any());

        sender.sendMessage(userMessage, userMessageLog);

        ArgumentCaptor<EbMS3Exception> reportedError = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(reportedError.capture(), eq(userMessage));
        Assertions.assertSame(notTheRecipient, reportedError.getValue(), "The error of a response signed by another party must not be reported as the error of the receiver");
        verify(responseHandler, never()).verifyResponse(any(), any());
        ArgumentCaptor<ReliabilityDTO> reliability = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliability.capture());
        Assertions.assertEquals(ReliabilityChecker.CheckResult.SEND_FAIL, reliability.getValue().getReliabilityCheck());
    }

    /**
     * An ebMS error returned by the receiver is still reported as it is: its sender is authorized first, and the error
     * that the response carries is what gets reported for the attempt.
     */
    @Test
    void errorOfTheReceiverIsReportedAfterItsSenderIsAuthorized() throws Exception {
        UserMessage userMessage = mock(UserMessage.class, RETURNS_DEEP_STUBS);
        UserMessageLog userMessageLog = mock(UserMessageLog.class);
        UserMessageSender sender = prepareSender(userMessage, ReliabilityChecker.CheckResult.OK);
        EbMS3Exception errorOfTheResponse = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                .message("An error with severity failure, carried by the response")
                .build();
        when(responseHandler.verifyResponse(any(SOAPMessage.class), eq(messageId))).thenThrow(errorOfTheResponse);

        sender.sendMessage(userMessage, userMessageLog);

        InOrder inOrder = inOrder(authorizationServiceImpl, responseHandler);
        inOrder.verify(authorizationServiceImpl).authorizeSynchronousSignalSender(any(SOAPMessage.class), eq(userMessage), any());
        inOrder.verify(responseHandler).verifyResponse(any(SOAPMessage.class), eq(messageId));
        ArgumentCaptor<EbMS3Exception> reportedError = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(reportedError.capture(), eq(userMessage));
        Assertions.assertSame(errorOfTheResponse, reportedError.getValue(), "The error of the receiver is what gets reported for the attempt");
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
        ArgumentCaptor<ReliabilityDTO> reliability = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliability.capture());
        Assertions.assertEquals(ReliabilityChecker.CheckResult.SEND_FAIL, reliability.getValue().getReliabilityCheck());
    }

    /**
     * When the security profile of a response is determined from the response itself, the sender of the response is
     * authorized with that profile, which may differ from the profile of the sent message.
     */
    @Test
    void responseSecurityProfileIsDeterminedFromTheResponseWhenConfiguredSo(@Mock SOAPMessage response,
                                                                           @Mock SOAPPart soapPart,
                                                                           @Mock SOAPEnvelope soapEnvelope,
                                                                           @Mock SecurityProfileConfiguration sentMessageProfileConfiguration,
                                                                           @Mock SecurityProfileMetadata responseSecurityProfileMetadata,
                                                                           @Mock SecurityProfile responseSecurityProfile) throws Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(true);
        when(response.getSOAPPart()).thenReturn(soapPart);
        when(soapPart.getEnvelope()).thenReturn(soapEnvelope);
        when(soapService.getMessageWithSecurityProfileMetadata(any(Element.class))).thenReturn(new Ebms3MessagingWithSecurityProfileMetadata(null, responseSecurityProfileMetadata));
        when(securityProfileProvider.determineSecurityProfile(responseSecurityProfileMetadata)).thenReturn(responseSecurityProfile);

        SecurityProfile result = abstractUserMessageSender.getResponseSecurityProfile(response, sentMessageProfileConfiguration);

        Assertions.assertSame(responseSecurityProfile, result);
        verify(sentMessageProfileConfiguration, never()).getSecurityProfile();
    }

    @Test
    void responseSecurityProfileIsTheOneOfTheSentMessageByDefault(@Mock SOAPMessage response,
                                                                 @Mock SecurityProfileConfiguration sentMessageProfileConfiguration,
                                                                 @Mock SecurityProfile sentMessageSecurityProfile) throws Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE)).thenReturn(false);
        when(sentMessageProfileConfiguration.getSecurityProfile()).thenReturn(sentMessageSecurityProfile);

        SecurityProfile result = abstractUserMessageSender.getResponseSecurityProfile(response, sentMessageProfileConfiguration);

        Assertions.assertSame(sentMessageSecurityProfile, result);
        verifyNoInteractions(soapService);
    }

    private void verifyNoSuccessBusinessLogs() {
        verify(domibusLogger, never()).businessInfo(BUS_MESSAGE_RECEIPT_RECEIVED_SUCCESS, ProcessingType.PUSH);
        verify(domibusLogger, never()).businessInfo(BUS_MESSAGE_SEND_SUCCESS, ProcessingType.PUSH, senderName, receiverName);
        verify(domibusLogger, never()).businessInfo(BUS_TEST_MESSAGE_SEND_SUCCESS, ProcessingType.PUSH, senderName, receiverName);
    }

    private UserMessageSender prepareSender(UserMessage userMessage, ReliabilityChecker.CheckResult outcome) throws Exception {
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        Party senderParty = mock(Party.class);
        Party receiverParty = mock(Party.class);
        SOAPMessage request = mock(SOAPMessage.class);
        SOAPMessage response = mock(SOAPMessage.class);
        ResponseResult responseResult = mock(ResponseResult.class);
        SecurityProfileConfiguration profile = mock(SecurityProfileConfiguration.class, RETURNS_DEEP_STUBS);
        UserMessageSender sender = spy(abstractUserMessageSender);
        doReturn(domibusLogger).when(sender).getLog();
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(userMessage.getPartyInfo().getFromParty()).thenReturn(senderName);
        when(userMessage.getPartyInfo().getToParty()).thenReturn(receiverName);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(messageExchangeConfiguration);
        when(pModeProvider.getLegConfigurationByName("pushTestLeg")).thenReturn(legConfiguration);
        when(legConfiguration.getSecurity()).thenReturn(mock(Security.class));
        when(pModeProvider.getPartyByName("blue_gw")).thenReturn(senderParty);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(receiverParty);
        when(receiverParty.getName()).thenReturn(receiverName);
        when(securityProfileProvider.getSecurityProfileConfigurationForSending(legConfiguration, receiverParty)).thenReturn(profile);
        when(policyService.isNoSecurityPolicy(profile)).thenReturn(true);
        doReturn(request).when(sender).createSOAPMessage(userMessage, legConfiguration);
        when(userMessageSoapEnvelopeSpiDelegate.beforeSigningAndEncryption(request)).thenReturn(request);
        when(pModeService.getReceiverPartyEndpoint(receiverParty.getName(), receiverParty.getEndpoint(), receiverParty.isDynamic(), userMessage, null)).thenReturn("http://localhost");
        when(mshDispatcher.dispatch(request, "http://localhost", false, profile, legConfiguration, pModeKey)).thenReturn(response);
        when(responseHandler.verifyResponse(response, messageId)).thenReturn(responseResult);
        when(reliabilityChecker.check(messageId, request, response, responseResult, legConfiguration.getReliability())).thenReturn(outcome);

        return sender;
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
        final SecurityProfileException missingConfiguration = new SecurityProfileException(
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
        when(pModeService.getReceiverPartyEndpoint(receiverParty.getName(), receiverParty.getEndpoint(), receiverParty.isDynamic(), userMessage, null)).thenReturn(receiverURL);
        when(mshDispatcher.dispatch(soapMessage, receiverURL, false, securityProfileConfiguration, legConfiguration, pModeKey)).thenThrow(new OutOfMemoryError(attemptError));

        //tested method
        spySender.sendMessage(userMessage, userMessageLog);

        ArgumentCaptor<ReliabilityDTO> reliabilityCaptor = ArgumentCaptor.forClass(ReliabilityDTO.class);
        verify(reliabilityService).handleReliability(reliabilityCaptor.capture());
        Assertions.assertEquals(reliabilityCheckSuccessful, reliabilityCaptor.getValue().getReliabilityCheck());
    }
}
