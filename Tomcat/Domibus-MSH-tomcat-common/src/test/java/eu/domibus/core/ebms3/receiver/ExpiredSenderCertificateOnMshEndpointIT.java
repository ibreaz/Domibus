package eu.domibus.core.ebms3.receiver;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.pki.CertificateEntry;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.PKIUtil;
import org.apache.commons.lang3.time.DateUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests, on the real {@code /msh} endpoint, what the sender is told when it signs a message with a certificate that
 * has expired.
 * <p>
 * The certificate of the sender is validated on what WSS4J verified, so WSS4J is the first to meet an expired
 * certificate, and it reports it differently depending on how the certificate is trusted: as an invalid signature when
 * the certificate itself is in the truststore, and as a failed certificate path when only its issuer is. Whichever it
 * is, the sender must get the same answer, the one that names the cause: the ebMS error EBMS:0101, with a text that
 * says the certificate has expired or is not yet valid.
 * <p>
 * WSS4J checks the certificate before it verifies the signature, so this answer goes to whoever presents an expired
 * certificate that is still trusted, with or without its private key. The answer therefore carries nothing more than
 * the cause: the party the message claims to come from is written to the log of the receiving access point only.
 * <p>
 * The tests make the certificates themselves and add them to the truststore of the test configuration under aliases
 * of their own, which they remove afterwards.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class ExpiredSenderCertificateOnMshEndpointIT extends AbstractRequestToMshEndpointIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ExpiredSenderCertificateOnMshEndpointIT.class);

    private static final String EXPIRED_CERTIFICATE_ALIAS = "expired_sender";

    private static final String ISSUER_ALIAS = "issuer_of_expired_sender";

    private static final String SIGNATURE_ALGORITHM = "SHA256WITHRSA";

    /** The ebMS error for a signature that could not be validated. */
    private static final String FAILED_AUTHENTICATION = "EBMS:0101";

    private static final String CAUSE_TOLD_TO_THE_SENDER = "The certificate the message is signed with, or a certificate of its chain, has expired or is not yet valid";

    /** The name the PMode gives the party the message claims to come from. */
    private static final String CLAIMED_SENDER_NAME = "red_gw";

    @Autowired
    private MultiDomainCryptoService cryptoService;

    private final PKIUtil pkiUtil = new PKIUtil();

    private Domain domain;

    private String messageId;

    @BeforeEach
    void setUp() throws Exception {
        domain = domainContextProvider.getCurrentDomain();
        deleteAllMessages();
        uploadPMode();
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        LOG.putMDC(DomibusLogger.MDC_USER, "test_user");

        messageId = "expired-" + UUID.randomUUID() + "@domibus.eu";
    }

    @AfterEach
    void removeTheCertificatesOfTheTestFromTheTruststore() {
        cryptoService.removeCertificatesFromTrustStore(domain, List.of(EXPIRED_CERTIFICATE_ALIAS, ISSUER_ALIAS));
        itTestsService.deleteAllMessages(messageId);
    }

    /**
     * The certificate of the sender is itself in the truststore, as in a static configuration.
     */
    @Test
    void expiredCertificateThatIsItselfInTheTruststore() throws Exception {
        KeyPair senderKey = PKIUtil.generateKeyPair();
        X509Certificate expiredCertificate = pkiUtil.createCertificateWithSubject(serialNumber(), "CN=expired_sender,O=eDelivery,C=BE", daysFromNow(-30), daysFromNow(-1), senderKey);
        cryptoService.addCertificatesToTrustStore(domain, List.of(new CertificateEntry(EXPIRED_CERTIFICATE_ALIAS, expiredCertificate)), true);

        MockHttpServletResponse response = postToMshEndpoint(signedMessaging(userMessageFromRedToBlue(messageId), senderKey.getPrivate(), expiredCertificate));

        assertRejectedBecauseTheCertificateHasExpired(response);
    }

    /**
     * Only the issuer of the certificate of the sender is in the truststore, as with a PKI.
     */
    @Test
    void expiredCertificateWhoseIssuerIsInTheTruststore() throws Exception {
        KeyPair issuerKey = PKIUtil.generateKeyPair();
        X509Certificate issuerCertificate = pkiUtil.generateCertificate("CN=issuer_of_expired_sender,O=eDelivery,C=BE", serialNumber(), daysFromNow(-365), daysFromNow(365),
                null, null, null, null, null, SIGNATURE_ALGORITHM, null, true, issuerKey);
        KeyPair senderKey = PKIUtil.generateKeyPair();
        X509Certificate expiredCertificate = pkiUtil.generateCertificate("CN=expired_sender,O=eDelivery,C=BE", serialNumber(), daysFromNow(-30), daysFromNow(-1),
                issuerCertificate, issuerKey.getPrivate(), null, null, null, SIGNATURE_ALGORITHM, null, false, senderKey);
        cryptoService.addCertificatesToTrustStore(domain, List.of(new CertificateEntry(ISSUER_ALIAS, issuerCertificate)), true);

        MockHttpServletResponse response = postToMshEndpoint(signedMessaging(userMessageFromRedToBlue(messageId), senderKey.getPrivate(), expiredCertificate));

        assertRejectedBecauseTheCertificateHasExpired(response);
    }

    private void assertRejectedBecauseTheCertificateHasExpired(MockHttpServletResponse response) throws Exception {
        final String answer = response.getContentAsString();
        assertNull(userMessageLogDao.findByMessageId(messageId, MSHRole.RECEIVING), "A message signed with an expired certificate must not be received. Response: " + answer);
        assertTrue(answer.contains(FAILED_AUTHENTICATION), "The sender must be answered with the error for a signature that could not be validated. Response: " + answer);
        assertTrue(answer.contains(CAUSE_TOLD_TO_THE_SENDER), "The sender must be told that the certificate has expired or is not yet valid. Response: " + answer);
        assertFalse(answer.contains(CLAIMED_SENDER_NAME), "The answer must not name the party the message claims to come from: the signature was not verified. Response: " + answer);
    }

    private BigInteger serialNumber() {
        return BigInteger.valueOf(System.nanoTime());
    }

    private Date daysFromNow(int days) {
        return DateUtils.addDays(new Date(), days);
    }
}
