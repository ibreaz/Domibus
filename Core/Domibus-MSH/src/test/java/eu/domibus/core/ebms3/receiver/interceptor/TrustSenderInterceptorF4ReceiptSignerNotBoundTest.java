package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import eu.domibus.test.common.PKIUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Documents what {@link TrustSenderInterceptor#checkCertificateValidity} decides and what it leaves to the
 * authorization (finding F4).
 * <p>
 * The trust step decides on {@code CertificateService.isCertificateChainValid} alone (trust and revocation of the
 * certificate chain); the {@code sender} party name it receives is used for reporting. Its role is to establish that
 * the certificate WSS4J verified the signature with is valid, and to publish it.
 * <p>
 * Whose certificate it must be is decided afterwards, by the authorization of the sender: for user messages and pull
 * requests, and for receipts and errors, which are authorized against the party the message they refer to was sent
 * to. See {@code AuthorizationServiceImplF4SignalSenderTest}, and {@code IncomingPullReceiptHandlerF4OffPathTest},
 * {@code IncomingUserMessageReceiptHandlerF4OffPathTest}, {@code IncomingSignalErrorHandlerF4NoAuthTest} and
 * {@code AbstractUserMessageSenderTest} for where it is applied.
 * <p>
 * The CRL/OCSP outcome is simulated via {@code isCertificateChainValid}; the control shows an untrusted/revoked
 * certificate is rejected by the trust step.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class TrustSenderInterceptorF4ReceiptSignerNotBoundTest {

    private static final BigInteger SIGNER_SERIAL = BigInteger.valueOf(3003);

    private final PKIUtil pkiUtil = new PKIUtil();

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected Wss4JMultiDomainCryptoProvider crypto;

    @Mock
    private CertificateService certificateService;

    @InjectMocks
    private TrustSenderInterceptor trustSenderInterceptor;

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
    }

    @Test
    void trustStepAcceptsATrustedSignerWhateverPartyIsExpected_theAuthorizationBindsItToTheParty() throws Exception {
        X509Certificate signerCertificate = pkiUtil.createCertificate(SIGNER_SERIAL, null);
        stubTrust(true);

        // The same trusted certificate passes the trust step whichever party is expected: this step verifies trust
        // only, and the authorization of the sender binds the certificate to the party.
        boolean acceptedForPartyA = trustSenderInterceptor.checkCertificateValidity(List.of(signerCertificate), "party-A", true);
        boolean acceptedForPartyB = trustSenderInterceptor.checkCertificateValidity(List.of(signerCertificate), "party-B", true);

        assertTrue(acceptedForPartyA, "The trust step accepts a trusted signer");
        assertTrue(acceptedForPartyB, "The trust step does not depend on the expected party: binding the signer to a party is the authorization's job");
    }

    @Test
    void control_anUntrustedOrRevokedSignerIsRejected() throws Exception {
        X509Certificate signerCertificate = pkiUtil.createCertificate(SIGNER_SERIAL, null);
        stubTrust(false);

        boolean accepted = trustSenderInterceptor.checkCertificateValidity(List.of(signerCertificate), "party-A", true);

        assertFalse(accepted, "Control: an untrusted or revoked signer is rejected, so trust genuinely is the gate");
    }

    private void stubTrust(boolean trusted) throws Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(true);
        when(certificateService.extractLeafCertificateFromChain(any()))
                .thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).get(0));
        when(crypto.getX509Identifier(any())).thenReturn("alias");
        when(certificateService.isCertificateChainValid(any())).thenReturn(trusted);
    }
}
