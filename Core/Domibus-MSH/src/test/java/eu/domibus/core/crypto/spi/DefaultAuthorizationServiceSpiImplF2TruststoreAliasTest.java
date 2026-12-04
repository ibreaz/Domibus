package eu.domibus.core.crypto.spi;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicPartyNameGenerator;
import eu.domibus.test.common.PKIUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.Date;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Regression test for finding F2 at the default sender authorization, {@link DefaultAuthorizationServiceSpiImpl}.
 * <p>
 * The certificate handed to the authorization is the one WSS4J verified the signature with (see
 * {@code TrustSenderInterceptorF2EndToEndWss4jTest} and {@code AuthorizationServiceImplF2PushTest} /
 * {@code AuthorizationServiceImplF2PullTest}). This test shows what the default checks then decide when partner C
 * signs a message in the name of party A:
 * <ul>
 *   <li>the truststore-alias check ({@code domibus.sender.trust.validation.truststore_alias}, on by default) rejects C's
 *       certificate for party A, and accepts A's own certificate;</li>
 *   <li>the subject check ({@code domibus.sender.certificate.subject.check}) does the same.</li>
 * </ul>
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class DefaultAuthorizationServiceSpiImplF2TruststoreAliasTest {

    private static final String PARTY_A_ALIAS = "party_a";
    private static final String ATTACKER_C_ALIAS = "attacker_c";

    private final PKIUtil pkiUtil = new PKIUtil();

    @InjectMocks
    private DefaultAuthorizationServiceSpiImpl authorizationSpi =
            new DefaultAuthorizationServiceSpiImpl(Mockito.mock(DynamicPartyNameGenerator.class));

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    MultiDomainCryptoService multiDomainCertificateProvider;

    @Mock
    DomainContextProvider domainProvider;

    @Mock
    DomainContextProvider domainContextProvider;

    private X509Certificate certificateA;

    private X509Certificate certificateC;

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
    }

    @BeforeEach
    void partyAInTheTruststore() throws Exception {
        Date notBefore = new Date(System.currentTimeMillis() - 86_400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 86_400_000L);
        certificateA = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(4004), "CN=" + PARTY_A_ALIAS, notBefore, notAfter, PKIUtil.generateKeyPair());
        certificateC = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(3003), "CN=" + ATTACKER_C_ALIAS, notBefore, notAfter, PKIUtil.generateKeyPair());

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(true);
        when(multiDomainCertificateProvider.getCertificateFromTruststore(any(), eq(PARTY_A_ALIAS))).thenReturn(certificateA);
    }

    @Test
    void truststoreAliasCheck_rejectsThePartnerThatSignedAsAnotherParty() {
        assertThrows(AuthorizationException.class,
                () -> authorizationSpi.authorizeAgainstTruststoreAlias(certificateC, PARTY_A_ALIAS),
                "F2: C's certificate, the one WSS4J verified the signature with, does not match A's truststore entry");
    }

    @Test
    void truststoreAliasCheck_acceptsThePartysOwnCertificate() {
        assertDoesNotThrow(() -> authorizationSpi.authorizeAgainstTruststoreAlias(certificateA, PARTY_A_ALIAS),
                "A message party A signed itself is still authorized");
    }

    @Test
    void subjectCheck_rejectsThePartnerThatSignedAsAnotherParty() {
        assertThrows(AuthorizationException.class,
                () -> authorizationSpi.authorizeAgainstCertificateCNMatch(certificateC, PARTY_A_ALIAS),
                "F2: the subject of C's certificate does not contain A's alias");
    }

    @Test
    void subjectCheck_acceptsThePartysOwnCertificate() {
        assertDoesNotThrow(() -> authorizationSpi.authorizeAgainstCertificateCNMatch(certificateA, PARTY_A_ALIAS),
                "A message party A signed itself still passes the subject check");
    }
}
