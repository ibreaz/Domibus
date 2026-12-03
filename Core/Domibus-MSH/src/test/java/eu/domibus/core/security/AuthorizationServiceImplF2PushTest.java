package eu.domibus.core.security;

import eu.domibus.api.authorization.AuthorizationService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.certificate.CertificateExchangeType;
import eu.domibus.test.common.PKIUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.SOAPMessage;
import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression test for finding F2 on the push path, at {@link AuthorizationServiceImpl#authorizeUserMessage}. An incoming
 * user message is authorized against its From party with the sender certificate published on the SOAP message by
 * {@code TrustSenderInterceptor}, which is the certificate WSS4J verified the signature with (see
 * {@code TrustSenderInterceptorF2EndToEndWss4jTest}), not a certificate looked up in the raw security header.
 * <p>
 * This test pins the contract the fix relies on: {@code authorizeUserMessage} authorizes exactly the published
 * certificate. {@code DefaultAuthorizationServiceSpiImplF2TruststoreAliasTest} shows the default checks then reject a
 * signer that is not the From party. The pull-request counterpart is {@code AuthorizationServiceImplF2PullTest}.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class AuthorizationServiceImplF2PushTest {

    private static final BigInteger VERIFIED_SENDER_SERIAL = BigInteger.valueOf(2002);

    private static final String STORED_CHAIN_PEM = "pem-chain-published-on-the-message-by-TrustSenderInterceptor";

    private final PKIUtil pkiUtil = new PKIUtil();

    @Mock
    private CertificateService certificateService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private AuthorizationService authorizationService;

    @InjectMocks
    private AuthorizationServiceImpl authorizationServiceImpl;

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
    }

    @Test
    void userMessageIsAuthorizedWithTheSenderCertificatePublishedOnTheMessage(@Mock SOAPMessage request,
                                                                              @Mock UserMessage userMessage) throws Exception {
        X509Certificate verifiedSenderCertificate = pkiUtil.createCertificate(VERIFIED_SENDER_SERIAL, null);
        stubMessageWithStoredChain(request, List.of(verifiedSenderCertificate));

        authorizationServiceImpl.authorizeUserMessage(request, userMessage, null);

        assertEquals(VERIFIED_SENDER_SERIAL, authorizedSigningCertificate(userMessage).getSerialNumber(),
                "F2 push: the user message is authorized with the sender certificate published on the message, which is "
                        + "the one WSS4J verified the signature with");
    }

    private void stubMessageWithStoredChain(SOAPMessage request, List<X509Certificate> storedChain) throws Exception {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)).thenReturn(true);
        when(request.getProperty(CertificateExchangeType.getKey())).thenReturn(CertificateExchangeType.BINARY_SECURITY_TOKEN.name());
        when(request.getProperty(CertificateExchangeType.getValue())).thenReturn(STORED_CHAIN_PEM);
        when(certificateService.deserializeCertificateChainFromPemFormat(STORED_CHAIN_PEM, null)).thenReturn(storedChain);
        when(certificateService.extractLeafCertificateFromChain(storedChain)).thenReturn(storedChain.get(0));
    }

    private X509Certificate authorizedSigningCertificate(UserMessage userMessage) {
        ArgumentCaptor<X509Certificate> signingCertificateCaptor = ArgumentCaptor.forClass(X509Certificate.class);
        verify(authorizationService).authorize(any(), signingCertificateCaptor.capture(), eq(userMessage), any());
        return signingCertificateCaptor.getValue();
    }
}
