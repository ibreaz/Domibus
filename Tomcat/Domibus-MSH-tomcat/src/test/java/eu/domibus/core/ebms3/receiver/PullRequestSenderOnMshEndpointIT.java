package eu.domibus.core.ebms3.receiver;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.core.message.pull.MessagingLockDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests, on the real {@code /msh} endpoint, who may pull the messages waiting for a party: only the party that the pull
 * process names as initiator, identified by the certificate WSS4J verified the pull request with (finding F2 on pull).
 * <p>
 * A message waits on the pull MPC for the red access point. Pull requests are sent to the endpoint of the blue access
 * point through the whole server-side chain:
 * <ul>
 *   <li>signed by red, the request is answered with the message;</li>
 *   <li>signed by blue, a certificate that is trusted but is not the one of red, the request is rejected and the message
 *       stays where it was. This stands for any trusted partner pulling in the place of the initiator;</li>
 *   <li>signed by blue in a SOAP 1.1 envelope, the request is rejected too: an envelope that is not SOAP 1.2 is not
 *       accepted, whatever WSS4J verified in it.</li>
 * </ul>
 * The test configuration disables the trust verification of the sender certificate, and with it the authorization of
 * the sender. This test enables it, which is the default of a Domibus installation.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class PullRequestSenderOnMshEndpointIT extends AbstractRequestToMshEndpointIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PullRequestSenderOnMshEndpointIT.class);

    private static final String PULL_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull";

    /** The initiator of the pull process: the only party entitled to pull the message. */
    private static final String INITIATOR_ALIAS = "red_gw";

    /** A certificate that is trusted, but is not the one of the initiator of the pull process. */
    private static final String OTHER_TRUSTED_ALIAS = "blue_gw";

    /** The code Domibus reports a refused authorization with. */
    private static final String AUTHORIZATION_REFUSED = "A0001";

    @Autowired
    private MessagingLockDao messagingLockDao;

    private String messageId;

    private long messageEntityId;

    private String trustValidationBeforeTest;

    @BeforeEach
    void messageWaitingToBePulledByTheInitiator() throws Exception {
        trustValidationBeforeTest = domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING, "true");

        deleteAllMessages();
        uploadPMode();
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        LOG.putMDC(DomibusLogger.MDC_USER, "test_user");

        messageId = "pull-" + UUID.randomUUID() + "@domibus.eu";
        // the raw envelope of the message is not needed: no receipt is sent for it
        UserMessageLog userMessageLog = itTestsService.submitMessage(messageId, PULL_MPC, false);
        assertEquals(MessageStatus.READY_TO_PULL, userMessageLog.getMessageStatus());
        messageEntityId = userMessageLog.getEntityId();
    }

    @AfterEach
    void cleanUp() {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING, trustValidationBeforeTest);
        errorLogService.deleteErrorLogsByMessageIdInError(List.of(messageEntityId));
        itTestsService.deleteAllMessages(messageId);
        // the lock of a message that was not pulled would otherwise be offered to the pull request of the next test
        executeInTransaction(() -> messagingLockDao.delete(messageId));
    }

    @Test
    void pullRequestSignedByTheInitiatorIsAnswered() throws Exception {
        MockHttpServletResponse response = postToMshEndpoint(pullRequestSignedBy(INITIATOR_ALIAS));

        assertEquals(MessageStatus.WAITING_FOR_RECEIPT, statusOfTheWaitingMessage(), "Unexpected response: " + response.getContentAsString());
        assertTrue(response.getContentAsString().contains(messageId), "The response must carry the pulled message: " + response.getContentAsString());
    }

    @Test
    void pullRequestSignedByAnotherTrustedPartyIsRejected() throws Exception {
        MockHttpServletResponse response = postToMshEndpoint(pullRequestSignedBy(OTHER_TRUSTED_ALIAS));

        assertRejectedAsNotAuthorized(response);
    }

    @Test
    void pullRequestSignedByAnotherTrustedPartyInSoap11EnvelopeIsRejected() throws Exception {
        MockHttpServletResponse response = postToMshEndpoint(soap11PullRequestWithSoap12RoleSignedBy(OTHER_TRUSTED_ALIAS));

        assertEquals(MessageStatus.READY_TO_PULL, statusOfTheWaitingMessage(),
                "A party other than the initiator must not pull the message, whatever the SOAP version of its request. Response: " + response.getContentAsString());
        assertTrue(!response.getContentAsString().contains(messageId), "The response must not carry the message: " + response.getContentAsString());
    }

    private void assertRejectedAsNotAuthorized(MockHttpServletResponse response) throws Exception {
        assertEquals(MessageStatus.READY_TO_PULL, statusOfTheWaitingMessage(), "Unexpected response: " + response.getContentAsString());
        assertTrue(response.getContentAsString().contains(AUTHORIZATION_REFUSED), "Unexpected response: " + response.getContentAsString());
    }

    private MessageStatus statusOfTheWaitingMessage() {
        return itTestsService.findByMessageId(messageId, MSHRole.SENDING).getMessageStatus();
    }

    /**
     * A regular pull request for the pull MPC, signed with the private key of the given alias.
     */
    private String pullRequestSignedBy(String signerAlias) throws Exception {
        return signedMessaging(pullRequest(), signerAlias);
    }

    /**
     * The same pull request in a SOAP 1.1 envelope.
     */
    private String soap11PullRequestWithSoap12RoleSignedBy(String signerAlias) throws Exception {
        return signedMessagingInSoap11EnvelopeWithSoap12Role(pullRequest(), signerAlias);
    }

    private String pullRequest() {
        return "<eb:SignalMessage>"
                + "<eb:MessageInfo>"
                + "<eb:Timestamp>2026-12-02T10:00:00.000Z</eb:Timestamp>"
                + "<eb:MessageId>" + UUID.randomUUID() + "@domibus.eu</eb:MessageId>"
                + "</eb:MessageInfo>"
                + "<eb:PullRequest mpc=\"" + PULL_MPC + "\"/>"
                + "</eb:SignalMessage>";
    }
}
