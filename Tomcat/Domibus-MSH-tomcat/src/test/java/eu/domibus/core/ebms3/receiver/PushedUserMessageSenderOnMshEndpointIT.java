package eu.domibus.core.ebms3.receiver;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests, on the real {@code /msh} endpoint, who may push a user message in the name of a party: only that party,
 * identified by the certificate WSS4J verified the message with (finding F2 on push).
 * <p>
 * User messages that name the red access point as their sender are pushed to the endpoint of the blue access point
 * through the whole server-side chain:
 * <ul>
 *   <li>signed by red, the message is received and acknowledged with a receipt;</li>
 *   <li>signed by blue, a certificate that is trusted but is not the one of red, the message is rejected and nothing is
 *       stored. This stands for any trusted partner sending in the name of another one;</li>
 *   <li>signed by blue in a SOAP 1.1 envelope, the message is rejected too: an envelope that is not SOAP 1.2 is
 *       refused before the message is handled, whatever WSS4J verified in it.</li>
 * </ul>
 * The user messages carry no payload, so that a signature is all the security profile asks of them: what is tested is
 * the signer of the message alone.
 * <p>
 * The test configuration disables the trust verification of the sender certificate, and with it the authorization of
 * the sender. This test enables it, which is the default of a Domibus installation.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class PushedUserMessageSenderOnMshEndpointIT extends AbstractRequestToMshEndpointIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PushedUserMessageSenderOnMshEndpointIT.class);

    /** The party the user message names as its sender. */
    private static final String SENDER_ALIAS = "red_gw";

    /** A certificate that is trusted, but is not the one of the party the user message names as its sender. */
    private static final String OTHER_TRUSTED_ALIAS = "blue_gw";

    /** The code Domibus reports a refused authorization with. */
    private static final String AUTHORIZATION_REFUSED = "A0001";

    /** The ebMS error an envelope that is not SOAP 1.2 is refused with. */
    private static final String INVALID_HEADER = "EBMS:0009";

    private String messageId;

    private String trustValidationBeforeTest;

    @BeforeEach
    void enableTheTrustVerificationOfTheSender() throws Exception {
        trustValidationBeforeTest = domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING, "true");

        deleteAllMessages();
        uploadPMode();
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        LOG.putMDC(DomibusLogger.MDC_USER, "test_user");

        messageId = "push-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    void cleanUp() {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING, trustValidationBeforeTest);
        itTestsService.deleteAllMessages(messageId);
    }

    @Test
    void userMessageSignedByItsSenderIsReceived() throws Exception {
        MockHttpServletResponse response = postToMshEndpoint(signedMessaging(userMessageFromRedToBlue(messageId), SENDER_ALIAS));

        UserMessageLog receivedMessage = receivedMessageLog();
        assertNotNull(receivedMessage, "The message must be received. Response: " + response.getContentAsString());
        assertTrue(response.getContentAsString().contains("Receipt"), "The message must be acknowledged with a receipt: " + response.getContentAsString());
    }

    @Test
    void userMessageSignedByAnotherTrustedPartyIsRejected() throws Exception {
        MockHttpServletResponse response = postToMshEndpoint(signedMessaging(userMessageFromRedToBlue(messageId), OTHER_TRUSTED_ALIAS));

        assertNull(receivedMessageLog(), "A message that is not signed by the party it names as its sender must not be received. Response: " + response.getContentAsString());
        assertTrue(response.getContentAsString().contains(AUTHORIZATION_REFUSED), "Unexpected response: " + response.getContentAsString());
    }

    @Test
    void userMessageSignedByAnotherTrustedPartyInSoap11EnvelopeIsRejected() throws Exception {
        MockHttpServletResponse response = postToMshEndpoint(signedMessagingInSoap11EnvelopeWithSoap12Role(userMessageFromRedToBlue(messageId), OTHER_TRUSTED_ALIAS));

        assertNull(receivedMessageLog(),
                "A message that is not signed by the party it names as its sender must not be received, whatever the SOAP version of its envelope. Response: " + response.getContentAsString());
        // the reason matters: the message must be refused by the security checks, not pass them and fail later
        assertTrue(response.getContentAsString().contains(INVALID_HEADER),
                "The message must be refused as an envelope that is not SOAP 1.2, before it is handled as a user message. Response: " + response.getContentAsString());
    }

    /**
     * The log of the message as received by the blue access point; {@code null} when the message was not stored.
     */
    private UserMessageLog receivedMessageLog() {
        return userMessageLogDao.findByMessageId(messageId, MSHRole.RECEIVING);
    }
}
