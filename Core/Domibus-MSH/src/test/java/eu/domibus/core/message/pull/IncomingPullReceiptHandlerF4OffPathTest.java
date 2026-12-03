package eu.domibus.core.message.pull;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageState;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartyInfo;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityMatcher;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.SOAPMessage;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression test for finding F4 at {@link IncomingPullReceiptHandler}: the receipt of a pulled message must be signed
 * by the party the message was sent to.
 * <p>
 * The handler authorizes the sender of the receipt before anything else. This is a component-level test with mocked
 * collaborators. It shows that:
 * <ul>
 *   <li>a receipt whose signer is not authorized is rejected without touching the message: no lock is taken, the
 *       reliability check is not run and the message is not closed;</li>
 *   <li>a receipt whose signer is authorized and which passes the reliability check closes the message;</li>
 *   <li>a receipt whose signer is authorized but which fails the reliability check is refused (control).</li>
 * </ul>
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class IncomingPullReceiptHandlerF4OffPathTest {

    private static final String PULLED_MESSAGE_ID = "pulled-message-id";

    private static final long ENTITY_ID = 1L;

    @Mock
    private ReliabilityChecker reliabilityChecker;

    @Mock
    private ReliabilityMatcher pullReceiptMatcher;

    @Mock
    private PullMessageService pullMessageService;

    @Mock
    private EbMS3MessageBuilder messageBuilder;

    @Mock
    private ResponseHandler responseHandler;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    private SoapUtil soapUtil;

    @Mock
    private PartInfoDao partInfoDao;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private AuthorizationServiceImpl authorizationServiceImpl;

    @Mock
    private SecurityProfile securityProfile;

    @InjectMocks
    private IncomingPullReceiptHandler incomingPullReceiptHandler;

    @Mock
    private SOAPMessage request;

    @Mock
    private SOAPMessage sentSoapMessage;

    @Mock
    private UserMessageLog userMessageLog;

    @Mock
    private UserMessage pulledUserMessage;

    @Mock
    private PartyInfo partyInfo;

    @Mock
    private MessagingLock lock;

    @Mock
    private MessageExchangeConfiguration exchangeConfig;

    @Mock
    private LegConfiguration legConfiguration;

    @Mock
    private Reliability reliability;

    @Mock
    private ResponseResult responseResult;

    @Mock
    private PullRequestResult pullRequestResult;

    @BeforeEach
    void pulledMessageAwaitingItsReceipt() throws Exception {
        when(userMessageLog.getEntityId()).thenReturn(ENTITY_ID);
        when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.WAITING_FOR_RECEIPT);

        when(userMessageDao.findByEntityId(ENTITY_ID)).thenReturn(pulledUserMessage);
        when(pulledUserMessage.getEntityId()).thenReturn(ENTITY_ID);
        when(pulledUserMessage.getMessageId()).thenReturn(PULLED_MESSAGE_ID);
        when(pulledUserMessage.getPartyInfo()).thenReturn(partyInfo);
        when(partyInfo.getFromParty()).thenReturn("domibus-blue");
        when(partyInfo.getToParty()).thenReturn("domibus-red");
        when(pulledUserMessage.getConversationId()).thenReturn("conv-1");

        when(pullMessageService.getLock(PULLED_MESSAGE_ID)).thenReturn(lock);
        when(lock.getMessageState()).thenReturn(MessageState.WAITING);

        when(pModeProvider.findUserMessageExchangeContext(pulledUserMessage, MSHRole.SENDING, ProcessingType.PULL))
                .thenReturn(exchangeConfig);
        when(exchangeConfig.getLeg()).thenReturn("leg");
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        when(legConfiguration.getName()).thenReturn("leg");
        when(legConfiguration.getReliability()).thenReturn(reliability);

        // Drive getSoapMessage down the non-raw branch: build the sent message from the stored parts.
        when(pullReceiptMatcher.matchReliableReceipt(reliability)).thenReturn(false);
        when(partInfoDao.findPartInfoByUserMessageEntityId(ENTITY_ID)).thenReturn(Collections.emptyList());
        when(messageBuilder.buildSOAPMessage(pulledUserMessage, Collections.emptyList(), legConfiguration)).thenReturn(sentSoapMessage);

        when(responseHandler.verifyResponse(request, PULLED_MESSAGE_ID)).thenReturn(responseResult);
        when(responseResult.getResponseStatus()).thenReturn(ResponseHandler.ResponseStatus.OK);

        when(pullMessageService.updatePullMessageAfterIncomingReceipt(
                any(), any(), any(), any(), any(), any(), any())).thenReturn(pullRequestResult);
    }

    @Test
    void offPathPullReceiptIsRejectedBeforeTheMessageIsTouched() throws Exception {
        // The receipt would pass the reliability check.
        when(reliabilityChecker.check(PULLED_MESSAGE_ID, sentSoapMessage, request, responseResult, reliability, pullReceiptMatcher))
                .thenReturn(ReliabilityChecker.CheckResult.OK);
        EbMS3Exception notTheRecipient = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                .message("A0001:Authorization to access the targeted application refused")
                .build();
        doThrow(notTheRecipient).when(authorizationServiceImpl).authorizeAsynchronousSignalSender(request, pulledUserMessage, securityProfile);

        EbMS3Exception thrown = assertThrows(EbMS3Exception.class,
                () -> incomingPullReceiptHandler.handlePullRequestReceipt(request, PULLED_MESSAGE_ID, userMessageLog, securityProfile),
                "F4: a pull receipt signed by a party other than the one the message was sent to must be rejected");

        assertSame(notTheRecipient, thrown);
        verify(pullMessageService, never()).getLock(any());
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any(), any());
        verify(pullMessageService, never()).updatePullMessageAfterIncomingReceipt(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void pullReceiptOfTheRecipientIsAcceptedAndMessageClosed() throws Exception {
        when(reliabilityChecker.check(PULLED_MESSAGE_ID, sentSoapMessage, request, responseResult, reliability, pullReceiptMatcher))
                .thenReturn(ReliabilityChecker.CheckResult.OK);

        SOAPMessage result = incomingPullReceiptHandler.handlePullRequestReceipt(request, PULLED_MESSAGE_ID, userMessageLog, securityProfile);

        assertNull(result, "A valid pull receipt of the recipient is accepted (no error SOAP fault is returned to the sender)");
        verify(authorizationServiceImpl).authorizeAsynchronousSignalSender(request, pulledUserMessage, securityProfile);
        assertEquals(ReliabilityChecker.CheckResult.OK, capturedCheckResult(),
                "The pulled message is acknowledged on the receipt of the party it was sent to");
    }

    @Test
    void control_receiptFailingTheReliabilityCheckIsRefused(@Mock SOAPMessage errorResponse) throws Exception {
        when(reliabilityChecker.check(PULLED_MESSAGE_ID, sentSoapMessage, request, responseResult, reliability, pullReceiptMatcher))
                .thenReturn(ReliabilityChecker.CheckResult.PULL_FAILED);
        when(messageBuilder.getSoapMessage(any(EbMS3Exception.class))).thenReturn(errorResponse);

        SOAPMessage result = incomingPullReceiptHandler.handlePullRequestReceipt(request, PULLED_MESSAGE_ID, userMessageLog, securityProfile);

        assertSame(errorResponse, result, "Control: a receipt that fails the reliability check is answered with an error");
        assertEquals(ReliabilityChecker.CheckResult.PULL_FAILED, capturedCheckResult(),
                "Control: the message is not acknowledged when the receipt of the recipient fails the reliability check");
    }

    private ReliabilityChecker.CheckResult capturedCheckResult() {
        ArgumentCaptor<ReliabilityChecker.CheckResult> checkResultCaptor = ArgumentCaptor.forClass(ReliabilityChecker.CheckResult.class);
        verify(pullMessageService).updatePullMessageAfterIncomingReceipt(
                checkResultCaptor.capture(), eq(ResponseHandler.ResponseStatus.OK), eq(responseResult),
                eq(request), eq(userMessageLog), eq(legConfiguration), eq(pulledUserMessage));
        return checkResultCaptor.getValue();
    }
}
