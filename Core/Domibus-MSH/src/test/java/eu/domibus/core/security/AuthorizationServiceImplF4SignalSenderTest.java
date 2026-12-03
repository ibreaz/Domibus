package eu.domibus.core.security;

import eu.domibus.api.authorization.AuthorizationService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.certificate.CertificateExchangeType;
import eu.domibus.core.crypto.spi.model.AuthorizationError;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.test.common.PKIUtil;
import jakarta.xml.soap.SOAPMessage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Regression test for finding F4 at {@link AuthorizationServiceImpl}: a receipt or an error about a message this access
 * point sent must be signed by the party that message was sent to.
 * <p>
 * Being trusted is not enough for the signer of a signal. The signal is authorized with the certificate WSS4J verified
 * its signature with, which {@code TrustSenderInterceptor} publishes on the SOAP message, against the party the
 * referenced message was sent to ({@code AuthorizationServiceDelegate} names that party to the authorization
 * extension). This test pins the contract: the published certificate and the sent message are what gets authorized, a
 * rejection is not swallowed, and the signal is not authorized only where there is no verified certificate to
 * authorize.
 * <p>
 * A signal reaches the access point in two ways, and {@code TrustSenderInterceptor} verifies and publishes its
 * certificate under a different property for each: {@code domibus.sender.trust.validation.signal.sync.onreceiving} for
 * the response to a message the access point sent, {@code domibus.sender.trust.validation.onreceiving} for a signal the
 * MSH endpoint receives as a request. The authorization of each kind of signal follows the property its certificate was
 * published under, and no other.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class AuthorizationServiceImplF4SignalSenderTest {

    private static final BigInteger VERIFIED_SIGNAL_SIGNER_SERIAL = BigInteger.valueOf(4004);

    private static final String STORED_CHAIN_PEM = "pem-chain-published-on-the-signal-by-TrustSenderInterceptor";

    private final PKIUtil pkiUtil = new PKIUtil();

    @Mock
    private CertificateService certificateService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private AuthorizationService authorizationService;

    @InjectMocks
    private AuthorizationServiceImpl authorizationServiceImpl;

    @Mock
    private SOAPMessage signal;

    @Mock
    private UserMessage sentUserMessage;

    @Mock
    private SecurityProfile securityProfile;

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
    }

    @Test
    void synchronousSignalIsAuthorizedWithItsVerifiedCertificateForTheSentMessage() throws Exception {
        trustVerificationIsEnabledFor(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);
        X509Certificate verifiedSignalSigner = pkiUtil.createCertificate(VERIFIED_SIGNAL_SIGNER_SERIAL, null);
        stubSignalWithStoredChain(List.of(verifiedSignalSigner));

        authorizationServiceImpl.authorizeSynchronousSignalSender(signal, sentUserMessage, securityProfile);

        assertTheSignalWasAuthorizedWithItsVerifiedCertificate();
    }

    /**
     * A signal the MSH endpoint receives as a request, such as a pull receipt, is authorized under the property of the
     * messages the endpoint receives: its certificate was published under that one. The property of the synchronous
     * signals, disabled here, does not turn its authorization off.
     */
    @Test
    void asynchronousSignalIsAuthorizedWithItsVerifiedCertificateForTheSentMessage() throws Exception {
        trustVerificationIsEnabledFor(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
        X509Certificate verifiedSignalSigner = pkiUtil.createCertificate(VERIFIED_SIGNAL_SIGNER_SERIAL, null);
        stubSignalWithStoredChain(List.of(verifiedSignalSigner));

        authorizationServiceImpl.authorizeAsynchronousSignalSender(signal, sentUserMessage, securityProfile);

        assertTheSignalWasAuthorizedWithItsVerifiedCertificate();
    }

    /**
     * The rejection of the authorization extension is not swallowed. On the bean of the application,
     * {@code AuthorizationServiceInterceptor} then converts it into the ebMS error to report, as for user messages.
     */
    @Test
    void signalOfAPartyThatIsNotTheRecipientIsRejected() throws Exception {
        trustVerificationIsEnabledFor(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);
        X509Certificate verifiedSignalSigner = pkiUtil.createCertificate(VERIFIED_SIGNAL_SIGNER_SERIAL, null);
        stubSignalWithStoredChain(List.of(verifiedSignalSigner));
        AuthorizationException notTheRecipient = new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, "Signing certificate and truststore certificate do not match.");
        doThrow(notTheRecipient).when(authorizationService).authorizeSignalSender(any(), any(), eq(sentUserMessage), eq(securityProfile));

        AuthorizationException thrown = assertThrows(AuthorizationException.class,
                () -> authorizationServiceImpl.authorizeSynchronousSignalSender(signal, sentUserMessage, securityProfile));

        assertSame(notTheRecipient, thrown);
    }

    /**
     * With the trust verification of the certificates of synchronous signals disabled, no verified certificate is
     * published on the response, so there is nothing to authorize, as for a user message when its own trust
     * verification is disabled.
     */
    @Test
    void synchronousSignalIsNotAuthorizedWhenTheTrustVerificationOfSynchronousSignalsIsDisabled() throws Exception {
        trustVerificationIsEnabledFor(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);

        authorizationServiceImpl.authorizeSynchronousSignalSender(signal, sentUserMessage, securityProfile);

        verifyNoInteractions(authorizationService);
    }

    /**
     * With the trust verification of the messages the endpoint receives disabled, no verified certificate is published
     * on a signal received as a request: there is nothing to authorize, and the signal must not be rejected for it. The
     * property of the synchronous signals, enabled here, does not turn its authorization on.
     */
    @Test
    void asynchronousSignalIsNotAuthorizedWhenTheTrustVerificationOfReceivedMessagesIsDisabled() throws Exception {
        trustVerificationIsEnabledFor(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);
        when(signal.getProperty(CertificateExchangeType.getKey())).thenReturn(null);

        authorizationServiceImpl.authorizeAsynchronousSignalSender(signal, sentUserMessage, securityProfile);

        verifyNoInteractions(authorizationService);
    }

    /**
     * A signal without security, such as an unsigned ebMS error, identifies no sender.
     */
    @Test
    void signalWithoutSecurityIsNotAuthorized() throws Exception {
        trustVerificationIsEnabledFor(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);
        when(signal.getProperty(CertificateExchangeType.getKey())).thenReturn(CertificateExchangeType.NONE.name());

        authorizationServiceImpl.authorizeSynchronousSignalSender(signal, sentUserMessage, securityProfile);

        verifyNoInteractions(authorizationService);
    }

    /**
     * When the verification of the sender certificate is enabled but its outcome was not published on the signal, the
     * sender cannot be authorized: the signal is rejected, not accepted unchecked.
     */
    @Test
    void signalWithoutThePublishedOutcomeOfTheCertificateVerificationIsRejected() throws Exception {
        trustVerificationIsEnabledFor(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);
        when(signal.getProperty(CertificateExchangeType.getKey())).thenReturn(null);

        assertThrows(AuthorizationException.class,
                () -> authorizationServiceImpl.authorizeSynchronousSignalSender(signal, sentUserMessage, securityProfile));

        verifyNoInteractions(authorizationService);
    }

    private void assertTheSignalWasAuthorizedWithItsVerifiedCertificate() {
        ArgumentCaptor<X509Certificate> signingCertificateCaptor = ArgumentCaptor.forClass(X509Certificate.class);
        verify(authorizationService).authorizeSignalSender(any(), signingCertificateCaptor.capture(), eq(sentUserMessage), eq(securityProfile));
        assertEquals(VERIFIED_SIGNAL_SIGNER_SERIAL, signingCertificateCaptor.getValue().getSerialNumber(),
                "F4: the signal is authorized with the certificate published on it, the one WSS4J verified its signature with");
    }

    /**
     * Enables one of the two trust verification properties and disables the other, so that a test shows which one
     * governs the authorization.
     */
    private void trustVerificationIsEnabledFor(String enabledPropertyName) {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING))
                .thenReturn(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING.equals(enabledPropertyName));
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING))
                .thenReturn(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING.equals(enabledPropertyName));
    }

    private void stubSignalWithStoredChain(List<X509Certificate> storedChain) throws Exception {
        when(signal.getProperty(CertificateExchangeType.getKey())).thenReturn(CertificateExchangeType.KEY_INFO.name());
        when(signal.getProperty(CertificateExchangeType.getValue())).thenReturn(STORED_CHAIN_PEM);
        when(certificateService.deserializeCertificateChainFromPemFormat(STORED_CHAIN_PEM, null)).thenReturn(storedChain);
        when(certificateService.extractLeafCertificateFromChain(storedChain)).thenReturn(storedChain.get(0));
    }
}
