package eu.domibus.core.ebms3.sender;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.pki.CertificateEntry;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.test.common.PKIUtil;
import org.apache.commons.lang3.time.DateUtils;
import org.apache.wss4j.common.crypto.Merlin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.w3c.dom.Document;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Tests what the sending access point records when the response to a pushed user message is signed with a certificate
 * that has expired.
 * <p>
 * The user message is pushed through the real CXF client chain to a stub playing the receiving access point, which
 * answers with a receipt that is genuinely signed, with an expired certificate. WSS4J rejects the response, and it
 * reports the expired certificate differently depending on how the certificate is trusted: as an invalid signature
 * when the certificate itself is in the truststore, and as a failed certificate path when only its issuer is.
 * Whichever it is, the error recorded for the message must name the cause and the date, so that the administrator
 * knows that the other access point has to renew its certificate: the ebMS error EBMS:0101, with a text that says the
 * certificate has expired and when. The message is not acknowledged and stays to be sent again.
 * <p>
 * This error stays inside the sending access point, in its error log and in what its backend is notified of, so it
 * can carry the date.
 * <p>
 * The tests make the certificates themselves and add them to the truststore of the test configuration under aliases
 * of their own, which they remove afterwards.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@WireMockTest
class ExpiredResponseCertificateOnPushIT extends AbstractPushToStubbedReceiverIT {

    private static final String EXPIRED_CERTIFICATE_ALIAS = "expired_responder";

    private static final String ISSUER_ALIAS = "issuer_of_expired_responder";

    private static final String SIGNATURE_ALGORITHM = "SHA256WITHRSA";

    private static final String SIGNING_KEY_ALIAS = "responder";

    private static final String SIGNING_KEY_PASSWORD = "responder-password";

    @Autowired
    private MultiDomainCryptoService cryptoService;

    private final PKIUtil pkiUtil = new PKIUtil();

    private Domain domain;

    @BeforeEach
    void setUp() {
        domain = domainContextProvider.getCurrentDomain();
    }

    @AfterEach
    void removeTheCertificatesOfTheTestFromTheTruststore() {
        cryptoService.removeCertificatesFromTrustStore(domain, List.of(EXPIRED_CERTIFICATE_ALIAS, ISSUER_ALIAS));
    }

    /**
     * The certificate of the responder is itself in the truststore, as in a static configuration.
     */
    @Test
    void receiptSignedWithAnExpiredCertificateThatIsItselfInTheTruststore(WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        KeyPair responderKey = PKIUtil.generateKeyPair();
        X509Certificate expiredCertificate = pkiUtil.createCertificateWithSubject(serialNumber(), "CN=expired_responder,O=eDelivery,C=BE", daysFromNow(-30), daysFromNow(-1), responderKey);
        cryptoService.addCertificatesToTrustStore(domain, List.of(new CertificateEntry(EXPIRED_CERTIFICATE_ALIAS, expiredCertificate)), true);

        pushUserMessage(receiptSignedWith(responderKey.getPrivate(), expiredCertificate), 200, wireMockRuntimeInfo);

        assertRecordedAsAnExpiredCertificate();
    }

    /**
     * Only the issuer of the certificate of the responder is in the truststore, as with a PKI.
     */
    @Test
    void receiptSignedWithAnExpiredCertificateWhoseIssuerIsInTheTruststore(WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        KeyPair issuerKey = PKIUtil.generateKeyPair();
        X509Certificate issuerCertificate = pkiUtil.generateCertificate("CN=issuer_of_expired_responder,O=eDelivery,C=BE", serialNumber(), daysFromNow(-365), daysFromNow(365),
                null, null, null, null, null, SIGNATURE_ALGORITHM, null, true, issuerKey);
        KeyPair responderKey = PKIUtil.generateKeyPair();
        X509Certificate expiredCertificate = pkiUtil.generateCertificate("CN=expired_responder,O=eDelivery,C=BE", serialNumber(), daysFromNow(-30), daysFromNow(-1),
                issuerCertificate, issuerKey.getPrivate(), null, null, null, SIGNATURE_ALGORITHM, null, false, responderKey);
        cryptoService.addCertificatesToTrustStore(domain, List.of(new CertificateEntry(ISSUER_ALIAS, issuerCertificate)), true);

        pushUserMessage(receiptSignedWith(responderKey.getPrivate(), expiredCertificate), 200, wireMockRuntimeInfo);

        assertRecordedAsAnExpiredCertificate();
    }

    /**
     * The reliability checker is the mock of the test context: the error it is handed is the one that is written to the
     * error log of the message.
     */
    private void assertRecordedAsAnExpiredCertificate() throws Exception {
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
        ArgumentCaptor<EbMS3Exception> recordedError = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(recordedError.capture(), any());
        final String recordedDetail = recordedError.getValue().getErrorDetail();
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0101, recordedError.getValue().getEbMS3ErrorCode(), "Unexpected error: " + recordedDetail);
        assertTrue(recordedDetail.startsWith("The certificate the response is signed with, or a certificate of its chain, has expired [NotAfter:"),
                "The recorded error must say that the certificate has expired, and when. Recorded: " + recordedDetail);
        assertMessageStatus(MessageStatus.WAITING_FOR_RETRY);
    }

    /**
     * A receipt signed with a key the test made itself, which is not in the keystore of the test configuration.
     */
    private String receiptSignedWith(PrivateKey privateKey, X509Certificate certificate) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(SIGNING_KEY_ALIAS, privateKey, SIGNING_KEY_PASSWORD.toCharArray(), new Certificate[]{certificate});
        Merlin crypto = new Merlin();
        crypto.setKeyStore(keyStore);

        Document document = parse(receiptInSoap12Envelope());
        sign(document, crypto, SIGNING_KEY_ALIAS, SIGNING_KEY_PASSWORD);
        return serialize(document);
    }

    private BigInteger serialNumber() {
        return BigInteger.valueOf(System.nanoTime());
    }

    private Date daysFromNow(int days) {
        return DateUtils.addDays(new Date(), days);
    }
}
