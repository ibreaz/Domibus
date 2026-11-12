package eu.domibus.core.crypto;

import com.google.common.collect.Lists;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ebms3.model.*;
import eu.domibus.api.model.From;
import eu.domibus.api.model.PartyId;
import eu.domibus.api.model.PartyInfo;
import eu.domibus.api.model.To;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.crypto.spi.DomainCryptoServiceSpi;
import eu.domibus.core.crypto.spi.DomainSpi;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.spi.model.AuthenticationError;
import eu.domibus.core.crypto.spi.model.AuthenticationException;
import eu.domibus.core.crypto.spi.model.AuthorizationError;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.crypto.spi.model.TrustContext;
import eu.domibus.core.crypto.spi.model.UserMessageContext;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.mapper.usermessage.Ebms3UserMessageMapperImpl;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.message.mapper.Ebms3MessagingUserMessageDtoMapper;
import eu.domibus.core.security.DomibusAuthorizationError;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SecurityProviderServiceImpl;
import eu.domibus.core.util.xml.XMLUtilImpl;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.WebServiceException;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EXTENSION_IAM_TRUST_ENABLED;
import static eu.domibus.core.crypto.spi.AbstractCryptoServiceSpi.DEFAULT_AUTHENTICATION_SPI;
import static eu.domibus.messaging.MessageConstants.EMBS3_MESSAGING_OBJECT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomainCryptoServiceImplTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private eu.domibus.api.multitenancy.Domain domain;

    @Mock
    private CertificateService certificateService;

    @Mock
    private KeystorePersistenceService keystorePersistenceService;

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    private TrustContextUserMessageResolver trustContextUserMessageResolver;

    private static final X509Certificate[] CERTS = {Mockito.mock(X509Certificate.class)};

    private static final Collection<Pattern> NO_CONSTRAINTS = Collections.emptyList();

    private static final String CUSTOMS_PARTY_ID = "sti-taxud";

    private static final String TRADER_PARTY_ID = "BE00000001";

    private static final String EORI_PARTY_ID_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:eu-customs:EORI";

    private static final String PUSH_PMODE_KEY = pModeKey("c2t_IE3R01");

    private static final String PULL_PMODE_KEY = pModeKey("pull_c2t_IE3R01");

    private static final JAXBContext EBMS3_JAXB_CONTEXT = ebms3JaxbContext();

    @InjectMocks
    private DomainCryptoServiceImpl domainCryptoService;

    @BeforeEach
    public void setup() {
        
    }

    @Test
    public void init() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn("DEFAULT");
        when(dssSpi.getIdentifier()).thenReturn(dss);
        when(domain.getCode()).thenReturn("DEF");
        when(domain.getName()).thenReturn("DEFAULT");
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        domainCryptoService.init();

        verify(dssSpi).setDomain(new DomainSpi("DEF", "DEFAULT"));
        verify(dssSpi).init();
    }


    @Test
    void initTooManyProviderForGivenIdentifier() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn(dss);
        when(dssSpi.getIdentifier()).thenReturn(dss);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        Assertions.assertThrows(IllegalStateException.class, () -> domainCryptoService.init());
    }

    @Test
    void initNoProviderCorrespondToIdentifier() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        lenient().when(defaultSpi.getIdentifier()).thenReturn(dss);
        lenient().when(dssSpi.getIdentifier()).thenReturn(dss);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList());
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        Assertions.assertThrows(IllegalStateException.class, () -> domainCryptoService.init());
    }

    @Test
    public void initTrustStore() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn("DEFAULT");
        when(dssSpi.getIdentifier()).thenReturn(dss);
        when(domain.getCode()).thenReturn("DEF");
        when(domain.getName()).thenReturn("DEFAULT");
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        domainCryptoService.init();

        verify(dssSpi).setDomain(new DomainSpi("DEF", "DEFAULT"));
        verify(dssSpi).init();
    }

    @Test
    void addCertificateToKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);
        X509Certificate certificate = Mockito.mock(X509Certificate.class);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.addCertificateToKeyStore(certificate, "red_gw_cert", true));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).addCertificateToKeyStore(any(), any(), anyBoolean());
    }

    @Test
    void removeCertificateFromKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.removeCertificateFromKeyStore("red_gw_cert"));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).removeCertificateFromKeyStore(any());
    }

    @Test
    void replaceKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);
        KeyStoreContentInfo storeInfo = Mockito.mock(KeyStoreContentInfo.class);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.replaceKeyStore(storeInfo));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).replaceKeyStoreAndGetIssues(any());
    }

    @Test
    void addAndRemoveCertificate_writableKeyStore_delegatedToTheIamProvider() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        when(iamProvider.addCertificateToKeyStore(certificate, "green_gw", true)).thenReturn(true);
        when(iamProvider.removeCertificateFromKeyStore("green_gw")).thenReturn(true);

        Assertions.assertTrue(domainCryptoService.addCertificateToKeyStore(certificate, "green_gw", true));
        Assertions.assertTrue(domainCryptoService.removeCertificateFromKeyStore("green_gw"));
    }

    private DomainCryptoServiceSpi initWithKeyStoreReadOnly(boolean readOnly) {
        final DomainCryptoServiceSpi iamProvider = Mockito.mock(DomainCryptoServiceSpi.class);
        when(iamProvider.getIdentifier()).thenReturn(DEFAULT_AUTHENTICATION_SPI);
        when(domibusPropertyProvider.getProperty(domain, DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER)).thenReturn(DEFAULT_AUTHENTICATION_SPI);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(iamProvider));
        domainCryptoService.init();

        KeystorePersistenceInfo keyStorePersistenceInfo = Mockito.mock(KeystorePersistenceInfo.class);
        lenient().when(keyStorePersistenceInfo.isReadOnly()).thenReturn(readOnly);
        lenient().when(keyStorePersistenceInfo.getName()).thenReturn("domibus.keystore");
        lenient().when(keystorePersistenceService.getKeyStorePersistenceInfo()).thenReturn(keyStorePersistenceInfo);
        return iamProvider;
    }

    /**
     * When trust validation is disabled, none of the three verifyTrust overloads of the extension is called.
     */
    @Test
    void verifyTrust_trustValidationDisabled() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_EXTENSION_IAM_TRUST_ENABLED)).thenReturn(false);

        domainCryptoService.verifyTrust(CERTS, true, NO_CONSTRAINTS, NO_CONSTRAINTS);

        verify(iamProvider, never()).verifyTrust(any(X509Certificate[].class), anyBoolean(), any(), any());
        verify(iamProvider, never()).verifyTrust(any(X509Certificate[].class), anyBoolean(), any(), any(), any(), any());
        verify(iamProvider, never()).verifyTrust(any(TrustContext.class));
    }

    /*
     * Which received messages reach DomainCryptoServiceSpi#verifyTrust(TrustContext), and with which UserMessage.
     *
     * Domibus checks the signing certificate of every signed message it receives, in two roles:
     * - as a server, for a request another access point sends to it (a pushed UserMessage, a pull request, a receipt or
     *   error sent as its own request);
     * - as a client, for the response to a request it sent itself (the receipt or error answering a push, the UserMessage
     *   answering a pull request).
     * The TrustContext carries the received UserMessage, signed by its From party, or, for a receipt or error, the
     * UserMessage this access point sent and the signal answers, signed by its To party: the IAM provider gets the
     * UserMessage and the party to check the signing certificate against.
     * Each test builds the exchange the way Domibus leaves it for one kind of received message.
     */

    /**
     * A pushed UserMessage: another access point sends a UserMessage to this one (e.g. a trader pushing a declaration to
     * the customs access point). As a server, Domibus knows the UserMessage, its PMode data and its security profile, and
     * gives them to the IAM provider in the TrustContext, after the two older verifyTrust methods, with its sender (the
     * From party) as the signer.
     */
    @Test
    void verifyTrust_pushedUserMessage_trustContextCarriesTheUserMessageAndItsPmodeData() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled();
        Exchange exchange = receivedAsServer(messagingWithUserMessage(userMessage("pushed-message-id", TRADER_PARTY_ID, CUSTOMS_PARTY_ID)));
        UserMessagePmodeData pmodeData = new UserMessagePmodeData("t2c", "IE3F32", "BE00000001");
        exchange.put(PModeConstants.USER_MESSAGE_PMODE_DATA, pmodeData);
        SecurityProfileDTO securityProfileDTO = withSecurityProfile(exchange);

        verifyTrustOfReceivedMessage(receivedMessage(exchange));

        ArgumentCaptor<UserMessageDTO> userMessageOfOlderMethod = ArgumentCaptor.forClass(UserMessageDTO.class);
        verify(iamProvider).verifyTrust(CERTS, true, NO_CONSTRAINTS, NO_CONSTRAINTS);
        verify(iamProvider).verifyTrust(eq(CERTS), eq(true), eq(NO_CONSTRAINTS), eq(NO_CONSTRAINTS), userMessageOfOlderMethod.capture(), eq(securityProfileDTO));
        TrustContext trustContext = captureTrustContext(iamProvider);
        UserMessageContext userMessageContext = trustContext.getUserMessageContext();
        Assertions.assertEquals("pushed-message-id", userMessageContext.getUserMessageDTO().getMessageInfo().getMessageId());
        Assertions.assertSame(userMessageOfOlderMethod.getValue(), userMessageContext.getUserMessageDTO());
        Assertions.assertSame(pmodeData, userMessageContext.getUserMessagePmodeData());
        Assertions.assertSame(securityProfileDTO, userMessageContext.getSecurityProfileDTO());
        Assertions.assertSame(CERTS, trustContext.getTrustVerificationData().getCerts());
        Assertions.assertEquals(TRADER_PARTY_ID, trustContext.getSignerPartyId().getValue());
    }

    /**
     * A pull request: another access point asks this one for the next UserMessage waiting on an MPC (e.g. a trader
     * pulling from the customs access point). It is a signal message that answers no UserMessage, so there is no
     * UserMessage to put in a TrustContext: only the two older verifyTrust methods are called. Domibus then authorizes
     * the pull request with the IAM provider (IncomingPullRequestHandler, using the MPC), with the same certificate chain.
     */
    @Test
    void verifyTrust_pullRequestReceived_trustContextMethodNotCalled() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled();

        verifyTrustOfReceivedMessage(receivedMessage(receivedAsServer(messagingWithSignal(pullRequest()))));

        assertOnlyTheOlderVerifyTrustMethodsCalled(iamProvider);
    }

    /**
     * The UserMessage returned for a pull request this access point sent (e.g. a trader pulling from customs, checking
     * the customs signature on the pulled message). Domibus is the client: the received ebMS header is not parsed yet, and
     * the request it sent is a pull request, not a UserMessage. Only the two older verifyTrust methods are called; Domibus
     * authorizes the pulled UserMessage with the IAM provider right after (PullRequestSender).
     */
    @Test
    void verifyTrust_userMessageReceivedForPullRequest_trustContextMethodNotCalled() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled();

        verifyTrustOfReceivedMessage(receivedAsClient(messagingWithSignal(pullRequest()), PULL_PMODE_KEY));

        assertOnlyTheOlderVerifyTrustMethodsCalled(iamProvider);
    }

    /**
     * The receipt or error answering a UserMessage this access point pushed (e.g. customs pushing to a trader, the trader
     * acknowledging it in the response). Domibus is the client: the TrustContext carries the pushed UserMessage, read from
     * the request on the same exchange, with the PMode data of its PMode key, and the party it was pushed to (its To
     * party) as the signer. The receipt is not parsed at this point, so this holds for a receipt and an error alike.
     */
    @Test
    void verifyTrust_responseToPushedUserMessage_trustContextCarriesThePushedUserMessageSignedByItsToParty() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled();
        Message response = receivedAsClient(messagingWithUserMessage(userMessage("pushed-message-id", CUSTOMS_PARTY_ID, TRADER_PARTY_ID)), PUSH_PMODE_KEY);
        SecurityProfileDTO securityProfileDTO = withSecurityProfile(response.getExchange());

        verifyTrustOfReceivedMessage(response);

        assertOlderVerifyTrustMethodsCalledWithoutUserMessage(iamProvider, securityProfileDTO);
        UserMessageContext pushed = assertTrustContextCarriesUserMessageSignedByTrader(iamProvider, "pushed-message-id");
        Assertions.assertEquals("c2t", pushed.getUserMessagePmodeData().getServiceName());
        Assertions.assertEquals("IE3R01", pushed.getUserMessagePmodeData().getActionName());
        Assertions.assertEquals("sti-taxud", pushed.getUserMessagePmodeData().getPartyName());
        Assertions.assertSame(securityProfileDTO, pushed.getSecurityProfileDTO());
    }

    /**
     * A signing certificate refused by the module that verifies trust is reported to the other access point as the
     * security error EBMS_0101.
     */
    @Test
    void verifyTrust_certificateNotAccepted_sentAsEbms0101() throws WSSecurityException {
        Message response = pushedMessageResponseFailingWith(new AuthenticationException(AuthenticationError.EBMS_0101, "certificate not accepted"));

        EbMS3Exception sent = assertSentAsEbMS3Exception(response);

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0101, sent.getEbMS3ErrorCode());
    }

    /**
     * When the module that verifies trust also asks an authorization system, a failure that has nothing to do with the
     * certificate reaches the other access point as the same authorization error it gets from the authorization step.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("authorizationFailures")
    void verifyTrust_authorizationFailure_sentAsTheAuthorizationError(AuthorizationError authorizationError, ErrorCode.EbMS3ErrorCode expectedErrorCode, String expectedMessage) throws WSSecurityException {
        Message response = pushedMessageResponseFailingWith(new AuthorizationException(authorizationError, "authorization failure"));

        EbMS3Exception sent = assertSentAsEbMS3Exception(response);

        Assertions.assertEquals(expectedErrorCode, sent.getEbMS3ErrorCode());
        Assertions.assertEquals(expectedMessage, sent.getMessage());
    }

    private static Stream<Arguments> authorizationFailures() {
        return Stream.of(
                Arguments.of(AuthorizationError.AUTHORIZATION_REJECTED, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0001.toString()),
                Arguments.of(AuthorizationError.AUTHORIZATION_CONNECTION_REJECTED, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0002.toString()),
                Arguments.of(AuthorizationError.TECHNICAL_ISSUE, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0003.toString()),
                Arguments.of(AuthorizationError.AUTHORIZATION_OTHER, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0003.toString()),
                Arguments.of(AuthorizationError.AUTHORIZATION_SYSTEM_DOWN, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0004.toString()),
                Arguments.of(AuthorizationError.INVALID_FORMAT, ErrorCode.EbMS3ErrorCode.EBMS_0001, "authorization failure"));
    }

    /**
     * When the authorization module says which message it refused, the error sent back refers to that message, not to
     * the message id of the logging context.
     */
    @Test
    void verifyTrust_authorizationFailureNamingTheRefusedMessage_errorRefersToThatMessage() throws WSSecurityException {
        Message response = pushedMessageResponseFailingWith(new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, null, "refused-message-id", "authorization failure", null));

        EbMS3Exception sent = assertSentAsEbMS3ExceptionWhileReceiving(response, "received-message-id");

        Assertions.assertEquals("refused-message-id", sent.getRefToMessageId());
    }

    /**
     * When the authorization module does not say which message it refused, the error sent back refers to the message
     * being received.
     */
    @Test
    void verifyTrust_authorizationFailureWithoutMessageId_errorRefersToTheReceivedMessage() throws WSSecurityException {
        Message response = pushedMessageResponseFailingWith(new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, "authorization failure"));

        EbMS3Exception sent = assertSentAsEbMS3ExceptionWhileReceiving(response, "received-message-id");

        Assertions.assertEquals("received-message-id", sent.getRefToMessageId());
    }

    /**
     * The response to a UserMessage that this access point built and pushed: the TrustContext carries the pushed
     * UserMessage, taken from the ebMS header kept when the request was built, so the request is not parsed again.
     */
    @Test
    void verifyTrust_responseToUserMessageBuiltHere_trustContextCarriesItWithoutParsingTheRequest() throws Exception {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled(messageUtilFailingWhenParsing());
        SOAPMessage request = messageBuilder().buildSOAPMessage(storedUserMessage("pushed-message-id", TRADER_PARTY_ID), null, null);

        verifyTrustOfReceivedMessage(receivedAsClient(request, PUSH_PMODE_KEY));

        assertTrustContextCarriesUserMessageSignedByTrader(iamProvider, "pushed-message-id");
    }

    /**
     * The response to a PullRequest that this access point built: there is no UserMessage to put in a TrustContext, which
     * is known from the ebMS header kept when the request was built, so the request is not parsed again.
     */
    @Test
    void verifyTrust_responseToPullRequestBuiltHere_trustContextMethodNotCalledWithoutParsingTheRequest() throws Exception {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled(messageUtilFailingWhenParsing());
        Ebms3SignalMessage pullRequest = pullRequest();
        pullRequest.setMessageInfo(new Ebms3MessageInfo());
        SOAPMessage request = messageBuilder().buildSOAPMessage(pullRequest, null);

        verifyTrustOfReceivedMessage(receivedAsClient(request, PULL_PMODE_KEY));

        assertOnlyTheOlderVerifyTrustMethodsCalled(iamProvider);
    }

    /**
     * A receipt or an error sent as its own request: after pulling a UserMessage from this access point, the other
     * access point sends back its receipt, or an error, in a separate request (e.g. a trader acknowledging a message
     * pulled from customs). Domibus is the server: when it resolved the leg of the signal, it found the pulled UserMessage
     * by the signal's RefToMessageId. The TrustContext carries that UserMessage and its PMode data, and the party it was
     * sent to (its To party) as the signer.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("receiptAndErrorSignals")
    void verifyTrust_receiptOrErrorReceivedAsServer_trustContextCarriesTheAnsweredUserMessageSignedByItsToParty(String description, Ebms3SignalMessage signal) throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled();
        Exchange exchange = receivedAsServer(messagingWithSignal(signal));
        exchange.put(TrustContextUserMessageResolver.ANSWERED_USER_MESSAGE, storedUserMessage("pulled-message-id", TRADER_PARTY_ID));
        UserMessagePmodeData pmodeData = new UserMessagePmodeData("c2t", "IE3R01", "sti-taxud");
        exchange.put(PModeConstants.USER_MESSAGE_PMODE_DATA, pmodeData);

        verifyTrustOfReceivedMessage(receivedMessage(exchange));

        UserMessageContext pulled = assertTrustContextCarriesUserMessageSignedByTrader(iamProvider, "pulled-message-id");
        Assertions.assertSame(pmodeData, pulled.getUserMessagePmodeData());
    }

    static Stream<Arguments> receiptAndErrorSignals() {
        Ebms3SignalMessage receipt = new Ebms3SignalMessage();
        receipt.setReceipt(new Ebms3Receipt());
        Ebms3SignalMessage error = new Ebms3SignalMessage();
        Ebms3Error ebms3Error = new Ebms3Error();
        ebms3Error.setErrorCode(ErrorCode.EBMS_0004.getErrorCodeName());
        error.getError().add(ebms3Error);
        return Stream.of(Arguments.of("receipt", receipt), Arguments.of("error", error));
    }

    private DomainCryptoServiceSpi initWithTrustValidationEnabled() {
        return initWithTrustValidationEnabled(new MessageUtil(EBMS3_JAXB_CONTEXT, null, null, null, new XMLUtilImpl(domibusPropertyProvider), null, null, null));
    }

    private DomainCryptoServiceSpi initWithTrustValidationEnabled(MessageUtil messageUtil) {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_EXTENSION_IAM_TRUST_ENABLED)).thenReturn(true);
        domainCryptoService.trustContextUserMessageResolver = new TrustContextUserMessageResolver(new Ebms3MessagingUserMessageDtoMapper(), ebms3Converter(), messageUtil);
        return iamProvider;
    }

    private static Ebms3Converter ebms3Converter() {
        return new Ebms3Converter(null, new Ebms3UserMessageMapperImpl(null, null, null, null, null, null, null, null, null, null));
    }

    /**
     * Fails the test when the ebMS header of a request is parsed from its SOAP header.
     */
    private static MessageUtil messageUtilFailingWhenParsing() {
        return Mockito.mock(MessageUtil.class, invocation -> {
            throw new AssertionError("The ebMS header of the request was parsed again");
        });
    }

    /**
     * The builder Domibus uses for the messages it sends.
     */
    private EbMS3MessageBuilder messageBuilder() {
        EbMS3MessageBuilder messageBuilder = new EbMS3MessageBuilder(new SecurityProviderServiceImpl(domibusPropertyProvider));
        ReflectionTestUtils.setField(messageBuilder, "jaxbContext", EBMS3_JAXB_CONTEXT);
        ReflectionTestUtils.setField(messageBuilder, "xmlUtil", new XMLUtilImpl(domibusPropertyProvider));
        ReflectionTestUtils.setField(messageBuilder, "ebms3Converter", ebms3Converter());
        return messageBuilder;
    }

    private SecurityProfileDTO withSecurityProfile(Exchange exchange) {
        SecurityProfile securityProfile = new SecurityProfile("rsa", "RSA", 1);
        exchange.put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, new SecurityProfileConfiguration().securityProfile(securityProfile));
        SecurityProfileDTO securityProfileDTO = new SecurityProfileDTO();
        when(coreMapper.securityProfileApiToDTO(securityProfile)).thenReturn(securityProfileDTO);
        return securityProfileDTO;
    }

    private static Exchange receivedAsServer(Ebms3Messaging ebms3Messaging) {
        Exchange exchange = new ExchangeImpl();
        exchange.put(EMBS3_MESSAGING_OBJECT, ebms3Messaging);
        return exchange;
    }

    /**
     * The response to a request this access point sent: the exchange holds the request (its SOAP message and PMode key),
     * not the ebMS header of the response.
     */
    private static Message receivedAsClient(Ebms3Messaging request, String pModeKey) {
        return receivedAsClient(soapMessage(request), pModeKey);
    }

    private static Message receivedAsClient(SOAPMessage request, String pModeKey) {
        Message requestMessage = new MessageImpl();
        requestMessage.setContent(SOAPMessage.class, request);
        Exchange exchange = new ExchangeImpl();
        exchange.setOutMessage(requestMessage);
        exchange.put(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY, pModeKey);
        Message response = receivedMessage(exchange);
        response.put(Message.REQUESTOR_ROLE, Boolean.TRUE);
        return response;
    }

    private static Message receivedMessage(Exchange exchange) {
        Message receivedMessage = new MessageImpl();
        receivedMessage.setExchange(exchange);
        return receivedMessage;
    }

    private static SOAPMessage soapMessage(Ebms3Messaging ebms3Messaging) {
        try {
            SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
            EBMS3_JAXB_CONTEXT.createMarshaller().marshal(new ObjectFactory().createMessaging(ebms3Messaging), soapMessage.getSOAPHeader());
            return soapMessage;
        } catch (SOAPException | JAXBException e) {
            throw new IllegalStateException("Could not build the SOAP message", e);
        }
    }

    private static Ebms3UserMessage userMessage(String messageId, String fromPartyId, String toPartyId) {
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId(messageId);
        Ebms3PartyInfo partyInfo = new Ebms3PartyInfo();
        partyInfo.setFrom(new Ebms3From());
        partyInfo.getFrom().getPartyId().add(ebms3PartyId(fromPartyId));
        partyInfo.setTo(new Ebms3To());
        partyInfo.getTo().getPartyId().add(ebms3PartyId(toPartyId));
        Ebms3UserMessage userMessage = new Ebms3UserMessage();
        userMessage.setMessageInfo(messageInfo);
        userMessage.setPartyInfo(partyInfo);
        return userMessage;
    }

    private static Ebms3PartyId ebms3PartyId(String value) {
        Ebms3PartyId partyId = new Ebms3PartyId();
        partyId.setValue(value);
        partyId.setType(EORI_PARTY_ID_TYPE);
        return partyId;
    }

    /**
     * A UserMessage as UserMessageDao#findByMessageId returns it, with its parties loaded.
     */
    private static UserMessage storedUserMessage(String messageId, String toPartyId) {
        From from = new From();
        from.setFromPartyId(partyId(CUSTOMS_PARTY_ID));
        To to = new To();
        to.setToPartyId(partyId(toPartyId));
        PartyInfo partyInfo = new PartyInfo();
        partyInfo.setFrom(from);
        partyInfo.setTo(to);
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setPartyInfo(partyInfo);
        userMessage.setMessageProperties(new HashSet<>());
        return userMessage;
    }

    private static PartyId partyId(String value) {
        PartyId partyId = new PartyId();
        partyId.setValue(value);
        partyId.setType(EORI_PARTY_ID_TYPE);
        return partyId;
    }

    private static Ebms3SignalMessage pullRequest() {
        Ebms3PullRequest ebms3PullRequest = new Ebms3PullRequest();
        ebms3PullRequest.setMpc("http://www.example.com/mpc");
        Ebms3SignalMessage pullRequest = new Ebms3SignalMessage();
        pullRequest.setPullRequest(ebms3PullRequest);
        return pullRequest;
    }

    private static Ebms3Messaging messagingWithUserMessage(Ebms3UserMessage userMessage) {
        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        ebms3Messaging.setUserMessage(userMessage);
        return ebms3Messaging;
    }

    private static Ebms3Messaging messagingWithSignal(Ebms3SignalMessage signal) {
        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        ebms3Messaging.setSignalMessage(signal);
        return ebms3Messaging;
    }

    private static String pModeKey(String leg) {
        return String.join(PModeConstants.PMODEKEY_SEPARATOR, CUSTOMS_PARTY_ID, TRADER_PARTY_ID, "c2t", "IE3R01", "agreementV1.0", leg);
    }

    private void verifyTrustOfReceivedMessage(Message receivedMessage) throws WSSecurityException {
        try (MockedStatic<PhaseInterceptorChain> interceptorChain = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            interceptorChain.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(receivedMessage);
            domainCryptoService.verifyTrust(CERTS, true, NO_CONSTRAINTS, NO_CONSTRAINTS);
        }
    }

    /**
     * The response to a pushed UserMessage, whose trust verification fails with the given exception.
     */
    private Message pushedMessageResponseFailingWith(RuntimeException failure) throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithTrustValidationEnabled();
        doThrow(failure).when(iamProvider).verifyTrust(any(TrustContext.class));
        return receivedAsClient(messagingWithUserMessage(userMessage("pushed-message-id", CUSTOMS_PARTY_ID, TRADER_PARTY_ID)), PUSH_PMODE_KEY);
    }

    private EbMS3Exception assertSentAsEbMS3Exception(Message receivedMessage) {
        WebServiceException thrown = Assertions.assertThrows(WebServiceException.class, () -> verifyTrustOfReceivedMessage(receivedMessage));
        return Assertions.assertInstanceOf(EbMS3Exception.class, thrown.getCause());
    }

    /**
     * Like {@link #assertSentAsEbMS3Exception(Message)}, with the given message id in the logging context, as when
     * Domibus receives that message.
     */
    private EbMS3Exception assertSentAsEbMS3ExceptionWhileReceiving(Message receivedMessage, String receivedMessageId) {
        DomibusLogger logger = DomibusLoggerFactory.getLogger(DomainCryptoServiceImplTest.class);
        logger.putMDC(DomibusLogger.MDC_MESSAGE_ID, receivedMessageId);
        try {
            return assertSentAsEbMS3Exception(receivedMessage);
        } finally {
            logger.removeMDC(DomibusLogger.MDC_MESSAGE_ID);
        }
    }

    private static TrustContext captureTrustContext(DomainCryptoServiceSpi iamProvider) throws WSSecurityException {
        ArgumentCaptor<TrustContext> trustContext = ArgumentCaptor.forClass(TrustContext.class);
        verify(iamProvider).verifyTrust(trustContext.capture());
        return trustContext.getValue();
    }

    /**
     * Asserts that the TrustContext carries the UserMessage with the given id, sent by customs to the trader, and the
     * trader as the signer; returns the UserMessage context.
     */
    private static UserMessageContext assertTrustContextCarriesUserMessageSignedByTrader(DomainCryptoServiceSpi iamProvider, String messageId) throws WSSecurityException {
        TrustContext trustContext = captureTrustContext(iamProvider);
        Assertions.assertSame(CERTS, trustContext.getTrustVerificationData().getCerts());
        UserMessageContext userMessageContext = trustContext.getUserMessageContext();
        Assertions.assertEquals(messageId, userMessageContext.getUserMessageDTO().getMessageInfo().getMessageId());
        Assertions.assertEquals(CUSTOMS_PARTY_ID, userMessageContext.getUserMessageDTO().getPartyInfo().getFrom().getPartyId().iterator().next().getValue());
        Assertions.assertEquals(TRADER_PARTY_ID, trustContext.getSignerPartyId().getValue());
        Assertions.assertEquals(EORI_PARTY_ID_TYPE, trustContext.getSignerPartyId().getType());
        return userMessageContext;
    }

    private void assertOnlyTheOlderVerifyTrustMethodsCalled(DomainCryptoServiceSpi iamProvider) throws WSSecurityException {
        assertOlderVerifyTrustMethodsCalledWithoutUserMessage(iamProvider, null);
        verify(iamProvider, never()).verifyTrust(any(TrustContext.class));
    }

    private void assertOlderVerifyTrustMethodsCalledWithoutUserMessage(DomainCryptoServiceSpi iamProvider, SecurityProfileDTO securityProfileDTO) throws WSSecurityException {
        verify(iamProvider).verifyTrust(CERTS, true, NO_CONSTRAINTS, NO_CONSTRAINTS);
        verify(iamProvider).verifyTrust(CERTS, true, NO_CONSTRAINTS, NO_CONSTRAINTS, null, securityProfileDTO);
    }

    private static JAXBContext ebms3JaxbContext() {
        try {
            return JAXBContext.newInstance(Ebms3UserMessage.class.getPackage().getName());
        } catch (JAXBException e) {
            throw new IllegalStateException("Could not create the ebMS3 JAXB context", e);
        }
    }
}
