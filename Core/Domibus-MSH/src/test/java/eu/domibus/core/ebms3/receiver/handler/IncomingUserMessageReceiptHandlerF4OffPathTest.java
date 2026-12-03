package eu.domibus.core.ebms3.receiver.handler;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartyInfo;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.pull.IncomingPullReceiptHandler;
import eu.domibus.core.message.reliability.PushMatcher;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.security.AuthorizationServiceImpl;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression test for finding F4 at {@link IncomingUserMessageReceiptHandler}: a receipt that arrives on its own
 * connection for a pushed message must be signed by the party the message was sent to, and is checked with the
 * reliability the message requires.
 * <p>
 * The handler authorizes the sender of the receipt before anything else, and a receipt that echoes the user message is
 * accepted only where it is the expected receipt: for a Split-and-Join source message, which is not signed, and on a
 * leg that does not require non-repudiation. This is a component-level test with mocked collaborators; the content
 * checks themselves are tested with real envelopes in the {@code ReliabilityCheckerF4*} tests.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class IncomingUserMessageReceiptHandlerF4OffPathTest {

    private static final String SENT_MESSAGE_ID = "held-message-id";

    private static final long ENTITY_ID = 1L;

    @Mock
    private ReliabilityService reliabilityService;

    @Mock
    private ReliabilityChecker reliabilityChecker;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private EbMS3MessageBuilder messageBuilder;

    @Mock
    private ResponseHandler responseHandler;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    private Ebms3Converter ebms3Converter;

    @Mock
    private PartInfoDao partInfoDao;

    @Mock
    private IncomingPullReceiptHandler incomingPullReceiptHandler;

    @Mock
    private AuthorizationServiceImpl authorizationServiceImpl;

    @Mock
    private SecurityProfileProvider securityProfileProvider;

    @Mock
    private PushMatcher pushMatcher;

    @InjectMocks
    private IncomingUserMessageReceiptHandler incomingUserMessageReceiptHandler;

    @Mock
    private SOAPMessage request;

    @Mock
    private SOAPMessage sentSoapMessage;

    @Mock
    private UserMessageLog userMessageLog;

    @Mock
    private UserMessage sentUserMessage;

    @Mock
    private PartyInfo partyInfo;

    @Mock
    private LegConfiguration legConfiguration;

    @Mock
    private ResponseResult responseResult;

    @Mock
    private SecurityProfile securityProfile;

    @BeforeEach
    void pushedMessageAwaitingItsReceipt() throws Exception {
        when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.WAITING_FOR_RETRY);
        when(userMessageLog.getEntityId()).thenReturn(ENTITY_ID);
        when(userMessageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);

        when(userMessageDao.findByEntityId(ENTITY_ID)).thenReturn(sentUserMessage);
        when(sentUserMessage.getEntityId()).thenReturn(ENTITY_ID);
        when(sentUserMessage.getMessageId()).thenReturn(SENT_MESSAGE_ID);
        when(sentUserMessage.getPartyInfo()).thenReturn(partyInfo);
        when(partyInfo.getFromParty()).thenReturn("domibus-blue");
        when(partyInfo.getToParty()).thenReturn("domibus-red");
        when(sentUserMessage.isTestMessage()).thenReturn(false);

        when(pModeProvider.getLegConfiguration(sentUserMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(legConfiguration);
        when(legConfiguration.getName()).thenReturn("leg");

        when(partInfoDao.findPartInfoByUserMessageEntityId(ENTITY_ID)).thenReturn(Collections.emptyList());
        when(messageBuilder.buildSOAPMessage(sentUserMessage, Collections.emptyList(), legConfiguration)).thenReturn(sentSoapMessage);
        when(responseHandler.verifyResponse(request, SENT_MESSAGE_ID)).thenReturn(responseResult);
        when(reliabilityChecker.check(eq(SENT_MESSAGE_ID), eq(sentSoapMessage), eq(request), eq(responseResult), any(Reliability.class), eq(pushMatcher)))
                .thenReturn(ReliabilityChecker.CheckResult.OK);
    }

    @Test
    void offPathPushReceiptIsRejectedBeforeTheMessageIsTouched() throws Exception {
        EbMS3Exception notTheRecipient = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                .message("A0001:Authorization to access the targeted application refused")
                .build();
        doThrow(notTheRecipient).when(authorizationServiceImpl).authorizeAsynchronousSignalSender(request, sentUserMessage, securityProfile);

        EbMS3Exception thrown = assertThrows(EbMS3Exception.class,
                () -> incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile),
                "F4: a receipt signed by a party other than the one the message was sent to must be rejected");

        assertSame(notTheRecipient, thrown);
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any(), any());
        verify(reliabilityService, never()).handleReliability(any());
    }

    /**
     * On a leg that requires non-repudiation, the receipt of the recipient is checked with non-repudiation: echoing the
     * user message is not accepted in the place of the digests of the signed parts.
     */
    @Test
    void receiptForAMessageSentOnANonRepudiationLegIsCheckedWithNonRepudiation() throws Exception {
        when(legConfiguration.getReliability()).thenReturn(legReliability(true));

        SOAPMessage result = incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile);

        assertNull(result);
        verify(authorizationServiceImpl).authorizeAsynchronousSignalSender(request, sentUserMessage, securityProfile);
        Reliability receiptReliability = capturedReceiptReliability();
        assertTrue(receiptReliability.isNonRepudiation(),
                "F4: the receipt must be checked with non-repudiation when the leg requires it");
        assertEquals(ReplyPattern.RESPONSE, receiptReliability.getReplyPattern());
        verify(reliabilityService, times(1)).handleReliability(any());
    }

    @Test
    void receiptForAMessageSentOnALegWithoutNonRepudiationIsCheckedAsAReceptionAwarenessReceipt() throws Exception {
        when(legConfiguration.getReliability()).thenReturn(legReliability(false));

        incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile);

        assertFalse(capturedReceiptReliability().isNonRepudiation());
    }

    /**
     * A Split-and-Join source message is not signed, so there are no digests its receipt could list: the receipt echoes
     * the user message, even on a leg that requires non-repudiation for the fragments.
     */
    @Test
    void receiptForASourceMessageIsCheckedAsAReceptionAwarenessReceipt() throws Exception {
        when(sentUserMessage.isSourceMessage()).thenReturn(true);
        when(legConfiguration.getReliability()).thenReturn(legReliability(true));

        incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile);

        verify(authorizationServiceImpl).authorizeAsynchronousSignalSender(request, sentUserMessage, securityProfile);
        Reliability receiptReliability = capturedReceiptReliability();
        assertFalse(receiptReliability.isNonRepudiation());
        assertEquals(ReplyPattern.RESPONSE, receiptReliability.getReplyPattern());
    }

    /**
     * A receipt that is not a valid receipt for the message is rejected, and nothing else: its sender is answered with
     * an ebMS error, the failure is recorded in the error log, and the sent message is left as it was. A receipt that
     * proves nothing is no evidence that the sending failed, so it neither fails the message nor counts as a sending
     * attempt.
     */
    @Test
    void receiptRejectedByTheReliabilityCheckIsAnsweredWithAnErrorAndTheMessageIsNotTouched(@Mock SOAPMessage errorResponse) throws Exception {
        EbMS3Exception invalidReceipt = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                .message("Invalid NonRepudiationInformation: non repudiation information and request message do not match")
                .build();
        when(reliabilityChecker.check(eq(SENT_MESSAGE_ID), eq(sentSoapMessage), eq(request), eq(responseResult), any(Reliability.class), eq(pushMatcher)))
                .thenThrow(invalidReceipt);
        when(messageBuilder.getSoapMessage(any(EbMS3Exception.class))).thenReturn(errorResponse);

        SOAPMessage result = incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile);

        assertSame(errorResponse, result, "The sender of a rejected receipt must be answered with an ebMS error");
        assertRejectionReportedForTheSentMessage();
        verify(reliabilityChecker).handleEbms3Exception(invalidReceipt, sentUserMessage);
        verify(reliabilityService, never()).handleReliability(any());
    }

    /**
     * The same holds when the check fails without an exception, as when the echoed user message is not the sent one.
     * The check then only returns its result, so the handler is the one that has the rejection written to the error
     * log, as it is for a failure the check throws.
     */
    @Test
    void receiptFailingTheReliabilityCheckIsAnsweredWithAnErrorAndTheMessageIsNotTouched(@Mock SOAPMessage errorResponse) throws Exception {
        when(reliabilityChecker.check(eq(SENT_MESSAGE_ID), eq(sentSoapMessage), eq(request), eq(responseResult), any(Reliability.class), eq(pushMatcher)))
                .thenReturn(ReliabilityChecker.CheckResult.SEND_FAIL);
        when(messageBuilder.getSoapMessage(any(EbMS3Exception.class))).thenReturn(errorResponse);

        SOAPMessage result = incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile);

        assertSame(errorResponse, result, "The sender of a rejected receipt must be answered with an ebMS error");
        assertRejectionReportedForTheSentMessage();
        ArgumentCaptor<EbMS3Exception> errorForTheErrorLog = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(errorForTheErrorLog.capture(), eq(sentUserMessage));
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0302, errorForTheErrorLog.getValue().getEbMS3ErrorCode());
        assertTrue(errorForTheErrorLog.getValue().getErrorDetail().contains(ReliabilityChecker.CheckResult.SEND_FAIL.name()),
                "The error log entry must say how the check ended: " + errorForTheErrorLog.getValue().getErrorDetail());
        verify(reliabilityService, never()).handleReliability(any());
    }

    /**
     * The receipt is checked through the variant of the check that leaves the transaction of the handler alone. The
     * other variant marks the surrounding transaction for rollback when it rejects a receipt, which would turn the
     * answer to a rejected receipt into an unexpected rollback.
     */
    @Test
    void receiptIsNotCheckedThroughTheVariantThatMarksTheTransactionForRollback() throws Exception {
        incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile);

        verify(reliabilityChecker).check(eq(SENT_MESSAGE_ID), eq(sentSoapMessage), eq(request), eq(responseResult), any(Reliability.class), eq(pushMatcher));
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
    }

    private void assertRejectionReportedForTheSentMessage() {
        ArgumentCaptor<EbMS3Exception> reportedError = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(messageBuilder).getSoapMessage(reportedError.capture());
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0302, reportedError.getValue().getEbMS3ErrorCode());
        assertEquals(SENT_MESSAGE_ID, reportedError.getValue().getRefToMessageId());
    }

    /**
     * The receipt of a pulled message is handed to the pull handler together with the security profile the receipt was
     * signed with, which that handler needs to authorize the sender of the receipt.
     */
    @Test
    void receiptForAPulledMessageIsHandedToThePullHandlerWithTheSecurityProfileOfTheReceipt() throws Exception {
        when(userMessageLogDao.findByMessageId(SENT_MESSAGE_ID, MSHRole.SENDING)).thenReturn(userMessageLog);
        when(userMessageLog.getProcessingType()).thenReturn(ProcessingType.PULL);

        incomingUserMessageReceiptHandler.handleIncomingReceipt(request, SENT_MESSAGE_ID, securityProfile);

        verify(incomingPullReceiptHandler).handlePullRequestReceipt(request, SENT_MESSAGE_ID, userMessageLog, securityProfile);
    }

    private Reliability capturedReceiptReliability() throws Exception {
        ArgumentCaptor<Reliability> reliabilityCaptor = ArgumentCaptor.forClass(Reliability.class);
        verify(reliabilityChecker).check(eq(SENT_MESSAGE_ID), eq(sentSoapMessage), eq(request), eq(responseResult), reliabilityCaptor.capture(), eq(pushMatcher));
        return reliabilityCaptor.getValue();
    }

    private Reliability legReliability(boolean nonRepudiation) {
        Reliability reliability = new Reliability();
        reliability.setNonRepudiation(nonRepudiation);
        reliability.setReplyPattern(ReplyPattern.CALLBACK);
        return reliability;
    }
}
