package eu.domibus.core.ebms3.receiver;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.pull.MessagingLockDao;
import eu.domibus.core.message.pull.PullReceiptMatcher;
import eu.domibus.core.message.reliability.ReliabilityChecker;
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

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * Tests, on the real {@code /msh} endpoint, which of the two trust properties governs the check of the signer of a pull
 * receipt: a receipt that the access point receives as a request, on its own connection.
 * <p>
 * {@code domibus.sender.trust.validation.onreceiving} is the property of the messages the endpoint receives, and
 * {@code domibus.sender.trust.validation.signal.sync.onreceiving} the one of the signals that come back as the response
 * to a message the access point sent. The certificate of the signer of a request is verified and published under the
 * first one, so the check of who signed a receipt received as a request must follow the first one too:
 * <ul>
 *   <li>with the first disabled and the second enabled, a receipt from the party that pulled the message is accepted:
 *       no certificate was published for it, so its signer cannot and must not be checked;</li>
 *   <li>with the first enabled and the second disabled, a receipt signed by another trusted party is rejected.</li>
 * </ul>
 * The message is pulled through the endpoint by the red access point, the initiator of the pull process, so that it
 * waits for its receipt. The reliability checker is the mock of the test context and accepts any receipt it is given:
 * what is tested here is the check of the signer alone.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class PullReceiptSenderTrustSettingsOnMshEndpointIT extends AbstractRequestToMshEndpointIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PullReceiptSenderTrustSettingsOnMshEndpointIT.class);

    private static final String PULL_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull";

    /** The party the message is for: it pulls the message and is the only one entitled to acknowledge it. */
    private static final String RECIPIENT_ALIAS = "red_gw";

    /** A certificate that is trusted, but is not the one of the party the message is for. */
    private static final String OTHER_TRUSTED_ALIAS = "blue_gw";

    @Autowired
    private MessagingLockDao messagingLockDao;

    @Autowired
    private ReliabilityChecker reliabilityChecker;

    private String messageId;

    private long messageEntityId;

    private String trustValidationBeforeTest;

    private String signalTrustValidationBeforeTest;

    @BeforeEach
    void messageWaitingToBePulled() throws Exception {
        // The test context wraps this mock in a Spring proxy (transactional methods): reset and verify the mock itself.
        reliabilityChecker = AopTestUtils.getUltimateTargetObject(reliabilityChecker);
        trustValidationBeforeTest = domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
        signalTrustValidationBeforeTest = domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);

        deleteAllMessages();
        uploadPMode();
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        Mockito.when(reliabilityChecker.check(anyString(), any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any(Reliability.class), any(PullReceiptMatcher.class)))
                .thenReturn(ReliabilityChecker.CheckResult.OK);
        LOG.putMDC(DomibusLogger.MDC_USER, "test_user");

        messageId = "pull-" + UUID.randomUUID() + "@domibus.eu";
        // The raw envelope of the message is saved here, as the receipt handling needs it: the web service of the test
        // context does not hand the message to the interceptor that saves it when the pull request is answered.
        UserMessageLog userMessageLog = itTestsService.submitMessage(messageId, PULL_MPC, true);
        assertEquals(MessageStatus.READY_TO_PULL, userMessageLog.getMessageStatus());
        messageEntityId = userMessageLog.getEntityId();
    }

    @AfterEach
    void cleanUp() {
        setTrustValidation(trustValidationBeforeTest, signalTrustValidationBeforeTest);
        Mockito.reset(reliabilityChecker);
        errorLogService.deleteErrorLogsByMessageIdInError(List.of(messageEntityId));
        itTestsService.deleteAllMessages(messageId);
        executeInTransaction(() -> messagingLockDao.delete(messageId));
    }

    @Test
    void receiptOfTheRecipientIsAcceptedWhenOnlyTheTrustVerificationOfReceivedMessagesIsDisabled() throws Exception {
        setTrustValidation("false", "true");
        pullTheMessageAsTheRecipient();

        MockHttpServletResponse response = postToMshEndpoint(pullReceiptSignedBy(RECIPIENT_ALIAS));

        assertEquals(MessageStatus.ACKNOWLEDGED, statusOfTheMessage(),
                "The receipt of the party that pulled the message must acknowledge it. Response: " + response.getContentAsString());
    }

    @Test
    void receiptOfAnotherTrustedPartyIsRejectedWhenOnlyTheTrustVerificationOfSynchronousSignalsIsDisabled() throws Exception {
        setTrustValidation("true", "false");
        pullTheMessageAsTheRecipient();

        MockHttpServletResponse response = postToMshEndpoint(pullReceiptSignedBy(OTHER_TRUSTED_ALIAS));

        assertEquals(MessageStatus.WAITING_FOR_RECEIPT, statusOfTheMessage(),
                "A receipt signed by a party other than the one the message is for must not acknowledge it. Response: " + response.getContentAsString());
    }

    private void setTrustValidation(String onReceiving, String signalSyncOnReceiving) {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING, onReceiving);
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING, signalSyncOnReceiving);
    }

    private void pullTheMessageAsTheRecipient() throws Exception {
        MockHttpServletResponse response = postToMshEndpoint(signedSignal(pullRequest(), RECIPIENT_ALIAS));
        assertEquals(MessageStatus.WAITING_FOR_RECEIPT, statusOfTheMessage(), "The message must have been pulled. Response: " + response.getContentAsString());
    }

    private MessageStatus statusOfTheMessage() {
        return itTestsService.findByMessageId(messageId, MSHRole.SENDING).getMessageStatus();
    }

    private String pullReceiptSignedBy(String signerAlias) throws Exception {
        return signedSignal(pullReceipt(), signerAlias);
    }

    private String pullRequest() {
        return "<eb:MessageInfo>"
                + "<eb:Timestamp>2026-12-02T10:00:00.000Z</eb:Timestamp>"
                + "<eb:MessageId>" + UUID.randomUUID() + "@domibus.eu</eb:MessageId>"
                + "</eb:MessageInfo>"
                + "<eb:PullRequest mpc=\"" + PULL_MPC + "\"/>";
    }

    /**
     * A receipt for the pulled message. Its content is not what is tested: the reliability checker accepts any.
     */
    private String pullReceipt() {
        return "<eb:MessageInfo>"
                + "<eb:Timestamp>2026-12-02T10:00:01.000Z</eb:Timestamp>"
                + "<eb:MessageId>" + UUID.randomUUID() + "@domibus.eu</eb:MessageId>"
                + "<eb:RefToMessageId>" + messageId + "</eb:RefToMessageId>"
                + "</eb:MessageInfo>"
                + "<eb:Receipt><eb:UserMessage/></eb:Receipt>";
    }
}
