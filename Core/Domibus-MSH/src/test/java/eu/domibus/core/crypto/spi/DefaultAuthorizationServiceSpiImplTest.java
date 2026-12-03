package eu.domibus.core.crypto.spi;

import eu.domibus.core.util.SecurityProviderServiceImpl;
import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.api.util.RegexUtil;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.crypto.spi.model.AuthorizationError;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.pull.PullContext;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicPartyNameGenerator;
import eu.domibus.ext.domain.PullRequestDTO;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.test.common.MessageTestUtility;
import eu.domibus.test.common.PKIUtil;
import org.hamcrest.CoreMatchers;
import eu.domibus.api.security.SecurityProfileConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigInteger;
import java.security.Principal;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.test.common.CertificateTestUtils.loadCertificateFromPKCS12File;
import static eu.domibus.test.common.PKIUtil.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
public class DefaultAuthorizationServiceSpiImplTest {

    private final DomibusPropertyProvider securityProviderProperties = org.mockito.Mockito.mock(DomibusPropertyProvider.class);

    private final SecurityProviderService securityProviderService = new SecurityProviderServiceImpl(securityProviderProperties);

    private static final String RESOURCE_PATH = "src/test/resources/eu/domibus/core/security/";
    private static final String TEST_KEYSTORE = "testauthkeystore.p12";
    private static final String TEST_TRUSTSTORE = "testauthtruststore.p12";
    private static final String ALIAS_CN_AVAILABLE = "blue_gw";
    private static final String ALIAS_TEST_AUTH = "test_auth";
    private static final String TEST_KEYSTORE_PASSWORD = "test123";
    private static final String SENDER_PARTY_NAME = "domibus-blue";


    @Spy
    @InjectMocks
    DefaultAuthorizationServiceSpiImpl defaultAuthorizationServiceSpi =
            new DefaultAuthorizationServiceSpiImpl(new DynamicPartyNameGenerator(securityProviderService));

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    MessageExchangeService messageExchangeService;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomainContextProvider domainProvider;

    @Mock
    RegexUtil regexUtil;

    @Mock
    MultiDomainCryptoService multiDomainCryptoService;

    @Mock
    CertificateService certificateService;

    @Mock
    SecurityProfileService securityProfileService;

    @Mock
    DomibusCoreMapper domibusCoreMapper;

    PKIUtil pkiUtil = new PKIUtil();

    @Test
    public void testGetIdentifier() {
        Assertions.assertEquals(DefaultAuthorizationServiceSpiImpl.DEFAULT_IAM_AUTHORIZATION_IDENTIFIER, defaultAuthorizationServiceSpi.getIdentifier());
    }

    @Test
    public void testFormatting() {
        X509Certificate certificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        assertNotNull(certificate);

        String excMessage = "Signing certificate and truststore certificate do not match.";
        excMessage += String.format("Truststore certificate: %s", certificate.toString());

        System.out.println(excMessage);

        String excMessage2 = String.format("Sender alias verification failed. Signing certificate CN does not contain the alias (%s): %s ", ALIAS_CN_AVAILABLE, certificate);
        System.out.println(excMessage2);

        String excMessage3 = String.format("Certificate subject [%s] does not match the regular expression configured [%s]", ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        System.out.println(excMessage3);
    }

    @Test
    public void authorizeAgainstCertificateCNMatchTestDisabled() {
        X509Certificate signingCertificate = null;
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(false);

        defaultAuthorizationServiceSpi.authorizeAgainstCertificateCNMatch(signingCertificate, "nobodywho");
    }

    @Test
    public void authorizeAgainstCertificateCNMatchTestNullCert() {
        X509Certificate signingCertificate = null;
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(true);

        defaultAuthorizationServiceSpi.authorizeAgainstCertificateCNMatch(signingCertificate, "nobodywho");
    }

    @Test
    void authorizeAgainstCertificateCNMatchTestExc() {
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(true);
        AuthorizationException nobodywho = assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorizeAgainstCertificateCNMatch(signingCertificate, "nobodywho"));
        Assertions.assertEquals(AuthorizationError.AUTHORIZATION_REJECTED, nobodywho.getAuthorizationError());
    }

    @Test
    public void authorizeAgainstCertificateCNMatchTestOk() {
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(true);

        defaultAuthorizationServiceSpi.authorizeAgainstCertificateCNMatch(signingCertificate, ALIAS_CN_AVAILABLE);
    }

    @Test
    public void authorizeAgainstCertificateSubjectExpressionTestNotOk() {
        X509Certificate signingCertificate = mock(X509Certificate.class);
        Principal dn = mock(Principal.class);
        String TRUST_EXP1 = ".*TEST.EU.*";
        String TRUST_EXP2 = ".*TEST1.EU";
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(List.of(TRUST_EXP1));
        when(signingCertificate.getSubjectDN()).thenReturn(dn);
        when(dn.getName()).thenReturn(TRUST_EXP2);

        Assertions.assertThrows(AuthorizationException.class, () -> defaultAuthorizationServiceSpi.authorizeAgainstCertificateSubjectExpression(signingCertificate));

    }

    @Test
    public void authorizeAgainstCertificateSubjectExpressionListTestOK() {
        X509Certificate signingCertificate = mock(X509Certificate.class);
        Principal dn = mock(Principal.class);
        String TRUST_EXP1 = ".*TEST.EU";
        String TRUST_EXP2 = ".*TEST1.EU";
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(List.of(TRUST_EXP1, TRUST_EXP2));
        when(signingCertificate.getSubjectDN()).thenReturn(dn);
        when(dn.getName()).thenReturn(TRUST_EXP1);
        when(regexUtil.matches(TRUST_EXP1, TRUST_EXP1)).thenReturn(true);

        defaultAuthorizationServiceSpi.authorizeAgainstCertificateSubjectExpression(signingCertificate);
    }


    @Test
    public void authorizeAgainstCertificatePolicyMatchTestDisabled() {
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_TEST_AUTH, TEST_KEYSTORE_PASSWORD);
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(null);

        defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME);
    }

    @Test
    public void authorizeAgainstCertificatePolicyMatchTestDynamicDiscoveryDisabled() throws Exception {
        //GIVEN
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null, null);
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(CERTIFICATE_POLICY_QCP_LEGAL);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(false);

        //WHEN
        defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME);

        //THEN
        verify(certificateService, never()).getCertificatePolicyIdentifiers(any(X509Certificate.class));
    }

    @Test
    public void authorizeAgainstCertificatePolicyMatchTestStaticSenderParty() throws Exception {
        //GIVEN
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null, null);
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(CERTIFICATE_POLICY_QCP_LEGAL);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(false);

        //WHEN
        defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME);

        //THEN
        verify(certificateService, never()).getCertificatePolicyIdentifiers(any(X509Certificate.class));
    }

    @Test
    public void authorizeAgainstCertificatePolicyMatchTestOK() throws Exception {
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null, Collections.singletonList(CERTIFICATE_POLICY_QCP_LEGAL));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(CERTIFICATE_POLICY_QCP_LEGAL);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(true);
        when(certificateService.getCertificatePolicyIdentifiers(any(X509Certificate.class))).thenReturn(Collections.singletonList(CERTIFICATE_POLICY_QCP_LEGAL));

        defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME);
    }

    @Test
    public void authorizeAgainstCertificatePolicyMatchTestOneFromListOK() throws Exception {
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null, Collections.singletonList(CERTIFICATE_POLICY_QCP_LEGAL));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(CERTIFICATE_POLICY_QCP_LEGAL + " , " + CERTIFICATE_POLICY_QCP_NATURAL + ", " + CERTIFICATE_POLICY_QCP_LEGAL_QSCD);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(true);
        when(certificateService.getCertificatePolicyIdentifiers(any(X509Certificate.class))).thenReturn(Collections.singletonList(CERTIFICATE_POLICY_QCP_NATURAL));

        defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME);
    }

    @Test
    public void authorizeAgainstCertificatePolicyMatchTestMultipletOK() throws Exception {
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null, Collections.singletonList(CERTIFICATE_POLICY_QCP_LEGAL));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(CERTIFICATE_POLICY_QCP_LEGAL_QSCD);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(true);
        when(certificateService.getCertificatePolicyIdentifiers(any(X509Certificate.class))).thenReturn(Arrays.asList(CERTIFICATE_POLICY_QCP_LEGAL_QSCD, CERTIFICATE_POLICY_QCP_LEGAL));

        defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME);
    }

    @Test
    public void authorizeAgainstCertificatePolicyMatchTestWithEmptyCertificatePolicy() throws Exception {
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null, null);
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(CERTIFICATE_POLICY_QCP_LEGAL_QSCD);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(true);
        when(certificateService.getCertificatePolicyIdentifiers(any(X509Certificate.class))).thenReturn(Collections.emptyList());

        //when
        AuthorizationException exception = assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME));

        assertEquals(AuthorizationError.AUTHORIZATION_REJECTED, exception.getAuthorizationError());
        assertThat(exception.getMessage(), CoreMatchers.containsString("has empty CertificatePolicy extension"));
    }

    @Test
    public void authorizeAgainstCertificatePolicyMatchTestWithMissMatchCertificatePolicy() throws Exception {
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null, null);
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS)).thenReturn(CERTIFICATE_POLICY_QCP_NATURAL_QSCD + "," + CERTIFICATE_POLICY_QCP_NATURAL);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(true);
        when(certificateService.getCertificatePolicyIdentifiers(any(X509Certificate.class))).thenReturn(Arrays.asList(CERTIFICATE_POLICY_QCP_LEGAL_QSCD, CERTIFICATE_POLICY_QCP_LEGAL));

        //when
        AuthorizationException exception = assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorizeAgainstCertificatePolicyMatch(signingCertificate, "nobodywho", SENDER_PARTY_NAME));

        assertEquals(AuthorizationError.AUTHORIZATION_REJECTED, exception.getAuthorizationError());
        assertThat(exception.getMessage(), CoreMatchers.containsString("does not contain any of the required certificate policies"));
    }


    @Test
    public void authorizeAgainstCertificateSubjectExpressionTestNullCert() {
        X509Certificate signingCertificate = null;

        defaultAuthorizationServiceSpi.authorizeAgainstCertificateSubjectExpression(signingCertificate);
        verify(domibusPropertyProvider, never()).getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION);

    }

    @Test
    void authorizeAgainstCertificateSubjectExpressionTestException() {
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(List.of("TEST.EU"));

        AuthorizationException exception = assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorizeAgainstCertificateSubjectExpression(signingCertificate));
        Assertions.assertEquals(AuthorizationError.AUTHORIZATION_REJECTED, exception.getAuthorizationError());
    }

    @Test
    public void authorizeAgainstCertificateSubjectExpressionTestDisable() {
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(Collections.emptyList());

        defaultAuthorizationServiceSpi.authorizeAgainstCertificateSubjectExpression(signingCertificate);
    }

    @Test
    public void authorizeAgainstTruststoreAliasTestDisable() {
        X509Certificate signingCertificate = null;
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(false);

        defaultAuthorizationServiceSpi.authorizeAgainstTruststoreAlias(signingCertificate, "nobodywho");
    }

    @Test
    public void authorizeAgainstTruststoreAliasTestNullCert() {
        X509Certificate signingCertificate = null;
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(true);

        defaultAuthorizationServiceSpi.authorizeAgainstTruststoreAlias(signingCertificate, "nobodywho");
    }

    @Test
    public void authorizeAgainstTruststoreAliasDynamicDiscovery() {
        X509Certificate signingCertificate = mock(X509Certificate.class);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(true);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        defaultAuthorizationServiceSpi.authorizeAgainstTruststoreAlias(signingCertificate, "nobodywho");
        // No further verification needed as FullVerifications is not required in Mockito
    }

    @Test
    public void authorizeAgainstTruststoreAliasTestOK() throws Exception {
        Domain domain = mock(Domain.class);
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(domainProvider.getCurrentDomain()).thenReturn(domain);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(true);
        when(multiDomainCryptoService.getCertificateFromTruststore(domain, ALIAS_CN_AVAILABLE)).thenReturn(loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_TRUSTSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD));

        defaultAuthorizationServiceSpi.authorizeAgainstTruststoreAlias(signingCertificate, ALIAS_CN_AVAILABLE);
    }


    @Test
    void authorizeAgainstTruststoreAliasTestNullTruststore() throws Exception {
        Domain domain = mock(Domain.class);
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(domainProvider.getCurrentDomain()).thenReturn(domain);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(true);
        when(multiDomainCryptoService.getCertificateFromTruststore(domain, ALIAS_CN_AVAILABLE)).thenReturn(null);

        Assertions.assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorizeAgainstTruststoreAlias(signingCertificate, ALIAS_CN_AVAILABLE));
    }


    @Test
    void authorizeAgainstTruststoreAliasTestNotOK() throws Exception {
        Domain domain = mock(Domain.class);
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_TEST_AUTH, TEST_KEYSTORE_PASSWORD);
        when(domainProvider.getCurrentDomain()).thenReturn(domain);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(true);
        when(multiDomainCryptoService.getCertificateFromTruststore(domain, ALIAS_CN_AVAILABLE)).thenReturn(loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_TRUSTSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD));

        Assertions.assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorizeAgainstTruststoreAlias(signingCertificate, ALIAS_CN_AVAILABLE));
    }

    @Test
    public void doAuthorizeTest() {
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_TEST_AUTH, TEST_KEYSTORE_PASSWORD);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(false);
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(Collections.emptyList());
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(false);

        defaultAuthorizationServiceSpi.doAuthorize(signingCertificate, ALIAS_TEST_AUTH, ALIAS_TEST_AUTH);

        verify(defaultAuthorizationServiceSpi, times(1)).authorizeAgainstTruststoreAlias(signingCertificate, ALIAS_TEST_AUTH);
        verify(defaultAuthorizationServiceSpi, times(1)).authorizeAgainstCertificateSubjectExpression(signingCertificate);
        verify(defaultAuthorizationServiceSpi, times(1)).authorizeAgainstCertificateCNMatch(signingCertificate, ALIAS_TEST_AUTH);
    }

    @Test
    public void authorizeUserMessageTest() {
        UserMessagePmodeData userMessagePmodeData = new UserMessagePmodeData("service", "action", ALIAS_TEST_AUTH);
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_TEST_AUTH, TEST_KEYSTORE_PASSWORD);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(false);
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(Collections.emptyList());
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(false);
        when(securityProfileService.getCertificateAliasForPurpose(eq(ALIAS_TEST_AUTH), any(), any())).thenReturn(ALIAS_TEST_AUTH);

        defaultAuthorizationServiceSpi.authorize(null, signingCertificate, null, MessageTestUtility.SECURITY_PROFILE_DTO_RSA, userMessagePmodeData);

        verify(defaultAuthorizationServiceSpi, times(1)).doAuthorize(signingCertificate, ALIAS_TEST_AUTH, ALIAS_TEST_AUTH);
    }

    /**
     * The sender of a signal is authorized like the sender of a user message, against the party the configuration data
     * names: the party the user message was sent to.
     */
    @Test
    void signalSenderIsAuthorizedAgainstThePartyTheUserMessageWasSentTo() {
        UserMessagePmodeData userMessagePmodeData = new UserMessagePmodeData("service", "action", ALIAS_TEST_AUTH);
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_TEST_AUTH, TEST_KEYSTORE_PASSWORD);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(false);
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(Collections.emptyList());
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(false);
        when(securityProfileService.getCertificateAliasForPurpose(eq(ALIAS_TEST_AUTH), any(), any())).thenReturn(ALIAS_TEST_AUTH);

        defaultAuthorizationServiceSpi.authorizeSignalSender(null, signingCertificate, null, MessageTestUtility.SECURITY_PROFILE_DTO_RSA, userMessagePmodeData);

        verify(defaultAuthorizationServiceSpi, times(1)).doAuthorize(signingCertificate, ALIAS_TEST_AUTH, ALIAS_TEST_AUTH);
    }

    /**
     * A signal signed with the certificate of a party other than the one the user message was sent to is refused: here
     * the subject check is enabled and the certificate does not carry the name of that party.
     */
    @Test
    void signalSignedWithTheCertificateOfAnotherPartyIsRefused() {
        final String partyTheUserMessageWasSentTo = "nobodywho";
        UserMessagePmodeData userMessagePmodeData = new UserMessagePmodeData("service", "action", partyTheUserMessageWasSentTo);
        X509Certificate certificateOfAnotherParty = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_CN_AVAILABLE, TEST_KEYSTORE_PASSWORD);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)).thenReturn(false);
        when(domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION)).thenReturn(Collections.emptyList());
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)).thenReturn(true);
        when(securityProfileService.getCertificateAliasForPurpose(eq(partyTheUserMessageWasSentTo), any(), any())).thenReturn(partyTheUserMessageWasSentTo);

        AuthorizationException refusal = assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorizeSignalSender(null, certificateOfAnotherParty, null, MessageTestUtility.SECURITY_PROFILE_DTO_RSA, userMessagePmodeData));

        Assertions.assertEquals(AuthorizationError.AUTHORIZATION_REJECTED, refusal.getAuthorizationError());
    }

    final String testMpcName = "mpc_for_test_name";
    final String testQualifiedMpc = "qualified_mpc_for_test";
    final PullContext pullContext = new PullContext(new Party(), new Party(), testQualifiedMpc);
    final PullRequestDTO pullRequestDTO = new PullRequestDTO(testQualifiedMpc);
    final PullRequestPmodeData pullRequestPmodeData = new PullRequestPmodeData(testMpcName);
    final SecurityProfileDTO securityProfileDTO = new SecurityProfileDTO(SecurityProfile.RSA, SecurityProfile.RSA, 1);

    @Test
    public void authorizePullTest(@Mock SecurityProfileConfiguration securityProfileConfig) throws Exception {
        X509Certificate signingCertificate = loadCertificateFromPKCS12File(RESOURCE_PATH + TEST_KEYSTORE, ALIAS_TEST_AUTH, TEST_KEYSTORE_PASSWORD);

        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(any())).thenReturn(securityProfileConfig);
        when(messageExchangeService.extractPullContextByMpc(eq(testQualifiedMpc), any())).thenReturn(pullContext);
        when(securityProfileService.getCertificateAliasForPurpose(any(), any(), any())).thenReturn(ALIAS_TEST_AUTH);
        doNothing().when(defaultAuthorizationServiceSpi).doAuthorize(signingCertificate, ALIAS_TEST_AUTH, null);

        defaultAuthorizationServiceSpi.authorize(null, signingCertificate, pullRequestDTO, securityProfileDTO, pullRequestPmodeData);

        verify(defaultAuthorizationServiceSpi, times(1)).doAuthorize(signingCertificate, ALIAS_TEST_AUTH, null);
    }

    @Test
    public void authorizePullTestSecurityProfileException() throws Exception {
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(SecurityProfile.RSA)).thenThrow(new SecurityProfileException("some error"));
        Assertions.assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorize(null, null, pullRequestDTO, securityProfileDTO, pullRequestPmodeData));

        verify(defaultAuthorizationServiceSpi, times(0)).doAuthorize(null, ALIAS_TEST_AUTH, null);
    }

    @Test
    public void authorizePullTestPullContextException(@Mock SecurityProfileConfiguration securityProfileConfig) throws Exception {
        // the security profile must resolve so that the flow actually reaches the pull context extraction
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(any())).thenReturn(securityProfileConfig);
        when(messageExchangeService.extractPullContextByMpc(eq(testQualifiedMpc), any(SecurityProfile.class))).thenThrow(new PModeException(DomibusCoreErrorCode.DOM_001, "pmode mismatch"));

        Assertions.assertThrows(AuthorizationException.class,
                () -> defaultAuthorizationServiceSpi.authorize(null, null, pullRequestDTO, securityProfileDTO, pullRequestPmodeData));

        verify(defaultAuthorizationServiceSpi, times(0)).doAuthorize(null, ALIAS_TEST_AUTH, null);
    }
}
