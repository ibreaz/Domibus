package eu.domibus.core.ebms3.receiver;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityMatcher;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import javax.xml.soap.SOAPMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.AopTestUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests, on the real {@code /msh} endpoint, what happens to a pushed message when a receipt for it arrives on its own
 * connection and is not a valid receipt.
 * <p>
 * A Split and Join source message was pushed and waits for its receipt, which the receiving access point sends on a
 * connection of its own once it has rejoined the fragments. The endpoint routes a receipt received this way to the
 * push receipt handling for a source message, or for a message whose leg is also the leg of a pull process. A receipt
 * that refers to the source message is sent to the endpoint, signed by the red access point, the party the message was
 * sent to:
 * <ul>
 *   <li>when the reliability check rejects the receipt, the sender of the receipt is answered with the ebMS error
 *       EBMS:0302, the failure is reported for the error log, and the message is left as it was: same status, same
 *       number of sending attempts. A receipt that proves nothing is no evidence that the sending failed. This holds
 *       whether the check rejects the receipt with an exception or by returning a failed result;</li>
 *   <li>when the reliability check accepts the receipt, the message is acknowledged.</li>
 * </ul>
 * The transaction of the receipt handler must complete in both cases: a rejected receipt used to mark it for rollback,
 * so that the sender of the receipt got a generic error in the place of the answer above.
 * <p>
 * The reliability checker is the mock of the test context: the tests make it reject or accept the receipt. What is
 * tested here is what the endpoint does with that outcome; the content checks of a receipt are tested in the
 * {@code ReliabilityCheckerF4*} unit tests.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class RejectedPushReceiptOnMshEndpointIT extends AbstractRequestToMshEndpointIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(RejectedPushReceiptOnMshEndpointIT.class);

    /** The party the message was sent to. */
    private static final String RECIPIENT_ALIAS = "red_gw";

    @Autowired
    private ReliabilityChecker reliabilityChecker;

    private String messageId;

    private long messageEntityId;

    private int sendAttemptsBeforeTheReceipt;

    @BeforeEach
    void pushedSourceMessageWaitingForItsReceipt() throws Exception {
        // The test context wraps this mock in a Spring proxy (transactional methods): reset and verify the mock itself.
        reliabilityChecker = AopTestUtils.getUltimateTargetObject(reliabilityChecker);
        deleteAllMessages();
        uploadPMode();
        when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        LOG.putMDC(DomibusLogger.MDC_USER, "test_user");

        messageId = itTestsService.sendMessageWithStatus(MessageStatus.WAITING_FOR_RECEIPT);
        executeInTransaction(() -> {
            UserMessage sourceMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
            sourceMessage.setSourceMessage(true);
            userMessageDao.update(sourceMessage);
        });
        UserMessageLog userMessageLog = sentMessageLog();
        assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLog.getMessageStatus());
        messageEntityId = userMessageLog.getEntityId();
        sendAttemptsBeforeTheReceipt = userMessageLog.getSendAttempts();
    }

    @AfterEach
    void cleanUp() {
        Mockito.reset(reliabilityChecker);
        errorLogService.deleteErrorLogsByMessageIdInError(List.of(messageEntityId));
        itTestsService.deleteAllMessages(messageId);
    }

    @Test
    void rejectedReceiptIsAnsweredWithAnErrorAndLeavesTheMessageAsItWas() throws Exception {
        EbMS3Exception invalidReceipt = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                .message("Invalid NonRepudiationInformation: non repudiation information and request message do not match")
                .build();
        when(reliabilityChecker.check(anyString(), any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any(Reliability.class), any(ReliabilityMatcher.class)))
                .thenThrow(invalidReceipt);

        MockHttpServletResponse response = postToMshEndpoint(signedSignal(receiptForTheSentMessage(), RECIPIENT_ALIAS));

        assertTrue(response.getContentAsString().contains("EBMS:0302"), "The sender of the receipt must be told that its receipt is not valid. Response: " + response.getContentAsString());
        UserMessageLog userMessageLog = sentMessageLog();
        assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLog.getMessageStatus(), "A rejected receipt must not change the status of the message");
        assertEquals(sendAttemptsBeforeTheReceipt, userMessageLog.getSendAttempts(), "A rejected receipt must not count as a sending attempt");
        verify(reliabilityChecker).handleEbms3Exception(any(EbMS3Exception.class), any());
    }

    /**
     * The reliability check can also reject a receipt by returning a failed result, without an exception, as when a
     * receipt that echoes the user message does not echo the one that was sent. The outcome must be the same, and the
     * rejection must still be reported for the error log: the check itself reports nothing in that case.
     */
    @Test
    void receiptThatFailsTheCheckWithoutAnExceptionIsAnsweredAndReportedTheSameWay() throws Exception {
        when(reliabilityChecker.check(anyString(), any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any(Reliability.class), any(ReliabilityMatcher.class)))
                .thenReturn(ReliabilityChecker.CheckResult.SEND_FAIL);

        MockHttpServletResponse response = postToMshEndpoint(signedSignal(receiptForTheSentMessage(), RECIPIENT_ALIAS));

        assertTrue(response.getContentAsString().contains("EBMS:0302"), "The sender of the receipt must be told that its receipt is not valid. Response: " + response.getContentAsString());
        UserMessageLog userMessageLog = sentMessageLog();
        assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLog.getMessageStatus(), "A rejected receipt must not change the status of the message");
        assertEquals(sendAttemptsBeforeTheReceipt, userMessageLog.getSendAttempts(), "A rejected receipt must not count as a sending attempt");
        verify(reliabilityChecker).handleEbms3Exception(any(EbMS3Exception.class), any());
    }

    @Test
    void acceptedReceiptAcknowledgesTheMessage() throws Exception {
        when(reliabilityChecker.check(anyString(), any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any(Reliability.class), any(ReliabilityMatcher.class)))
                .thenReturn(ReliabilityChecker.CheckResult.OK);

        MockHttpServletResponse response = postToMshEndpoint(signedSignal(receiptForTheSentMessage(), RECIPIENT_ALIAS));

        assertEquals(MessageStatus.ACKNOWLEDGED, sentMessageLog().getMessageStatus(), "Unexpected response: " + response.getContentAsString());
    }

    private UserMessageLog sentMessageLog() {
        return itTestsService.findByMessageId(messageId, MSHRole.SENDING);
    }

    /**
     * A receipt that refers to the sent message. Its content is not what is tested: the reliability checker is told
     * what to make of it.
     */
    private String receiptForTheSentMessage() {
        return "<eb:MessageInfo>"
                + "<eb:Timestamp>2026-12-02T10:00:01.000Z</eb:Timestamp>"
                + "<eb:MessageId>" + UUID.randomUUID() + "@domibus.eu</eb:MessageId>"
                + "<eb:RefToMessageId>" + messageId + "</eb:RefToMessageId>"
                + "</eb:MessageInfo>"
                + "<eb:Receipt><eb:UserMessage/></eb:Receipt>";
    }
}
