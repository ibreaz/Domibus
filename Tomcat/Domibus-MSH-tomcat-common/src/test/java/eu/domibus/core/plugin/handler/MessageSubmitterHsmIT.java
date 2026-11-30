package eu.domibus.core.plugin.handler;

import com.github.tomakehurst.wiremock.WireMockServer;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pmode.PModeArchiveInfo;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.MessageEvent;
import eu.domibus.common.MessageSendSuccessEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.common.PayloadSubmittedEvent;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.MessagesLogServiceImpl;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.nonrepudiation.NonRepudiationChecker;
import eu.domibus.core.message.receipt.AS4ReceiptService;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SubmissionUtil;
import eu.domibus.test.common.pkcs11.MockPkcs11Provider;
import jakarta.xml.soap.SOAPMessage;
import org.apache.wss4j.common.crypto.Merlin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static eu.domibus.test.common.DomibusMTDomains.DOMAIN_RED;
import static eu.domibus.test.common.DomibusMTDomains.getDomain;
import static eu.domibus.test.common.SubmissionUtil.DOMIBUS_BLUE;
import static eu.domibus.test.common.SubmissionUtil.DOMIBUS_RED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@TestPropertySource(properties = {
        //global HSM properties
        "domibus.extension.iam.pkcs11.enabled=true",
        "domibus.security.keystore.persistenceType=PKCS11",
        "domibus.extension.iam.pkcs11.provider.name=" + MockPkcs11Provider.PROVIDER_NAME,
        "domibus.extension.iam.pkcs11.keystore.type=PKCS11",
        "domibus.extension.iam.pkcs11.keystore.init.string=",
        "domibus.security.keystore.type=PKCS11",
        "domibus.security.keystore.password=" + MockPkcs11Provider.KEYSTORE_PASSWORD,
        "domibus.security.key.private.alias=blue_gw",
        //domain HSM properties
        "default.domibus.extension.iam.pkcs11.enabled=true",
        "default.domibus.security.keystore.persistenceType=PKCS11",
        "default.domibus.extension.iam.pkcs11.provider.name=" + MockPkcs11Provider.PROVIDER_NAME,
        "default.domibus.extension.iam.pkcs11.keystore.type=PKCS11",
        "default.domibus.extension.iam.pkcs11.keystore.init.string=",
        "default.domibus.security.keystore.type=PKCS11",
        "default.domibus.security.keystore.password=" + MockPkcs11Provider.KEYSTORE_PASSWORD,
        "default.domibus.security.key.private.alias=blue_gw"
})
class MessageSubmitterHsmIT extends AbstractTomcatTestIT {

    static {
        //force the mock PKCS11 provider to register itself before Spring crypto init runs
        MockPkcs11Provider.register();
    }

    public static final String DOMIBUS_MESSAGE_ID = "MessageSubmitterHsmIT" + UUID.randomUUID() + "@domibus.eu";

    @Autowired
    protected SubmissionUtil submissionUtil;

    @Autowired
    BackendConnectorProvider backendConnectorProvider;

    @Autowired
    MessageSubmitter messageSubmitter;

    @Autowired
    MessagesLogServiceImpl messagesLogService;

    @Autowired
    UserMessageDao userMessageDao;

    @Autowired
    DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    DomainContextProvider domainContextProvider;

    @Autowired
    KeystorePersistenceService keystorePersistenceService;

    @Autowired
    MSHDispatcher mshDispatcher;

    @Autowired
    ReliabilityChecker reliabilityChecker;

    @Autowired
    AutowireCapableBeanFactory beanFactory;

    @Autowired
    AS4ReceiptService receiptService;

    @Autowired
    MessageUtil messageUtil;

    @Autowired
    XMLUtil xmlUtil;

    @Autowired
    MultiDomainCryptoService multiDomainCryptoService;

    // The shared IT context makes NonRepudiationCheckerMock primary.
    @Autowired
    @Qualifier("nonRepudiationCheckerImpl")
    NonRepudiationChecker productionNonRepudiationChecker;

    @SuppressWarnings("rawtypes")
    BackendConnector backendConnector = Mockito.mock(BackendConnector.class);

    @BeforeEach
    void before() {
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);
        when(backendConnector.getRequiredNotifications()).thenReturn(NotificationType.DEFAULT_PUSH_NOTIFICATIONS);
        assertTrue(domibusPropertyProvider.isHsmDomain(), "The test requires the properties set for HSM");

        assertCurrentDomainIsUsingHsm();
    }

    private void assertCurrentDomainIsUsingHsm() {
        assertEquals("PKCS11",
                domibusPropertyProvider.getProperty(domainContextProvider.getCurrentDomain(),
                        DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEYSTORE_PERSISTENCE_TYPE),
                "default domain must resolve persistence type to PKCS11");
        KeystorePersistenceInfo info = keystorePersistenceService.getKeyStorePersistenceInfo();
        assertTrue(info.isReadOnly(), "Domain must be initialized with HSM keystore persistence info (must be read-only)");
        assertFalse(info.isDownloadable(), "Domain must be initialized with HSM keystore persistence info (must be non-downloadable)");
    }

    @AfterEach
    void clean() {
        itTestsService.deleteAllMessages(DOMIBUS_MESSAGE_ID);
    }

    @Test
    void messageSendSuccessWithHsm() throws Exception {
        //given
        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        Submission submission = submissionUtil.createSubmission();
        uploadPMode();

        //when
        final String messageId = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME).getAs4MessageId();

        //then
        //legacy configuration (no explicit Security Profile on the leg/party): no security profile is recorded
        assertUserMessageAndUserMessageLogAfterSubmission(messageId, submission, DOMIBUS_BLUE, DOMIBUS_RED, null);

        //cleanup
        itTestsService.resetBackJmsManager(savedJmsManagerField);
        itTestsService.deleteAllMessages(messageId);
    }

    private void assertUserMessageAndUserMessageLogAfterSubmission(String messageId,
                                                                   Submission submission,
                                                                   String expectedPartyFrom,
                                                                   String expectedPartyTo,
                                                                   String expectedSecurityProfile) {
        ArgumentCaptor<PayloadSubmittedEvent> payloadSubmittedEventCaptor = ArgumentCaptor.forClass(PayloadSubmittedEvent.class);
        Mockito.verify(backendConnector, Mockito.times(1)).payloadSubmittedEvent(payloadSubmittedEventCaptor.capture());
        final PayloadSubmittedEvent submittedEvent = payloadSubmittedEventCaptor.getValue();
        assertSubmittedEvent(submittedEvent, messageId, expectedPartyFrom, expectedPartyTo);

        ArgumentCaptor<MessageSendSuccessEvent> messageSendSuccessEventCaptor = ArgumentCaptor.forClass(MessageSendSuccessEvent.class);
        Mockito.verify(backendConnector, Mockito.times(1)).messageSendSuccess(messageSendSuccessEventCaptor.capture());
        final MessageSendSuccessEvent sendSuccessEvent = messageSendSuccessEventCaptor.getValue();
        assertSubmittedEvent(sendSuccessEvent, messageId, expectedPartyFrom, expectedPartyTo);
        Assertions.assertNotNull(sendSuccessEvent.getMessageEntityId());

        final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
        Assertions.assertNotNull(userMessageLog);
        assertEquals(MessageStatus.ACKNOWLEDGED, userMessageLog.getMessageStatus());
        assertEquals(MSHRole.SENDING, userMessageLog.getMshRole().getRole());
        Assertions.assertNotNull(userMessageLog.getAcknowledged());
        Assertions.assertEquals(expectedSecurityProfile, userMessageLog.getSecurityProfile());

        final UserMessage userMessage = userMessageDao.findByEntityId(userMessageLog.getEntityId());
        Assertions.assertNotNull(userMessage);
        assertEquals(submission.getRefToMessageId(), userMessage.getRefToMessageId());
        assertEquals(submission.getAction(), userMessage.getActionValue());
        assertEquals(submission.getService(), userMessage.getServiceValue());

        final HashMap<String, Object> filters = new HashMap<>();
        filters.put("receivedTo", new Date());
        messagesLogService.countAndFindPaged(MessageType.USER_MESSAGE, 0, 10, "received", false, filters, Collections.emptyList());
    }

    protected void assertSubmittedEvent(MessageEvent messageEvent, String expectedMessageId, String expectedPartyFrom, String expectedPartyTo) {
        assertEquals(expectedMessageId, messageEvent.getMessageId());
        assertEquals(expectedPartyFrom, messageEvent.getProps().get(MessageConstants.FROM_PARTY_ID));
        assertEquals(expectedPartyTo, messageEvent.getProps().get(MessageConstants.TO_PARTY_ID));
    }

    @Test
    void messageSendSuccessWithHsmVerifyingSenderCertificateAndSigning() throws Exception {
        PModeArchiveInfo originalPmode = pModeProvider.getCurrentPmode();
        byte[] originalPmodeBytes = originalPmode == null ? null : pModeProvider.getPModeFile(originalPmode.getId());
        Domain receiverDomain = getDomain(DOMAIN_RED);
        String signingAlias = domibusPropertyProvider.getProperty(receiverDomain, DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS);
        Merlin signingCrypto = new Merlin();
        signingCrypto.setKeyStore(multiDomainCryptoService.getKeyStore(receiverDomain));
        SignedAs4ReceiptTransformer receiptTransformer = new SignedAs4ReceiptTransformer(
                receiptService, messageUtil, xmlUtil, domainTaskExecutor, receiverDomain,
                SecurityContextHolder.getContext().getAuthentication(), signingCrypto, signingAlias,
                multiDomainCryptoService.getPrivateKeyPassword(receiverDomain, signingAlias));
        WireMockServer receiver = new WireMockServer(wireMockConfig().dynamicPort().extensions(receiptTransformer));

        MSHDispatcher realDispatcher = beanFactory.createBean(MSHDispatcher.class);
        ReliabilityChecker realReliabilityChecker = beanFactory.createBean(ReliabilityChecker.class);
        Object reliabilityTarget = AopTestUtils.getUltimateTargetObject(realReliabilityChecker);
        ReflectionTestUtils.setField(reliabilityTarget, "nonRepudiationChecker", productionNonRepudiationChecker);
        MSHDispatcher dispatcherMock = AopTestUtils.getUltimateTargetObject(mshDispatcher);
        ReliabilityChecker reliabilityMock = AopTestUtils.getUltimateTargetObject(reliabilityChecker);
        Submission submission = submissionUtil.createSubmission();
        submission.setMessageId(UUID.randomUUID() + "@domibus.eu");
        Object savedJmsManagerField = itTestsService.modifyJmsManagerToSubmitUserMessage();
        try {
            receiver.start();
            receiver.stubFor(post(urlEqualTo("/domibus/services/msh"))
                    .willReturn(aResponse().withTransformers(SignedAs4ReceiptTransformer.NAME)));
            uploadPMode(receiver.port());

            // Keep the shared Spring proxies while delegating their mocks to real, wired collaborators.
            doAnswer(invoc -> realDispatcher.dispatch(invoc.getArgument(0), invoc.getArgument(1), invoc.getArgument(2),
                    invoc.getArgument(3), invoc.getArgument(4), invoc.getArgument(5)))
                    .when(dispatcherMock).dispatch(any(), anyString(), anyBoolean(), any(), any(), anyString());
            doAnswer(invoc -> realReliabilityChecker.check(invoc.getArgument(0), invoc.getArgument(1),
                    invoc.getArgument(2), invoc.getArgument(3)))
                    .when(reliabilityMock).check(any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any(Reliability.class));

            String messageId = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME).getAs4MessageId();
            assertEquals(submission.getMessageId(), messageId);
            receiver.verify(1, postRequestedFor(urlEqualTo("/domibus/services/msh"))
                    .withRequestBody(containing("ds:Signature"))
                    .withRequestBody(containing("ds:SignatureValue"))
                    .withRequestBody(containing("CN=blue_gw")));
            ArgumentCaptor<ResponseResult> responseCaptor = ArgumentCaptor.forClass(ResponseResult.class);
            Mockito.verify(reliabilityMock).check(any(SOAPMessage.class), any(SOAPMessage.class), responseCaptor.capture(), any(Reliability.class));
            assertEquals(messageId, responseCaptor.getValue().getResponseMessaging().getSignalMessage().getMessageInfo().getRefToMessageId());
            assertUserMessageAndUserMessageLogAfterSubmission(messageId, submission, DOMIBUS_BLUE, DOMIBUS_RED, null);
        } finally {
            assertAll("Restore the sender and stop the receipt receiver",
                    () -> Mockito.reset(dispatcherMock, reliabilityMock),
                    () -> itTestsService.resetBackJmsManager(savedJmsManagerField),
                    () -> itTestsService.deleteAllMessages(submission.getMessageId()),
                    () -> {
                        if (originalPmodeBytes == null) {
                            deleteCurrentPMode();
                            pModeProvider.invalidateConfiguration();
                            assertNull(pModeProvider.getCurrentPmode());
                        } else {
                            pModeProvider.updatePModes(originalPmodeBytes, "Restore PMode after signed receipt IT");
                            assertArrayEquals(originalPmodeBytes, pModeProvider.getPModeFile(pModeProvider.getCurrentPmode().getId()));
                        }
                    },
                    receiver::stop,
                    () -> beanFactory.destroyBean(realDispatcher),
                    () -> beanFactory.destroyBean(realReliabilityChecker));
        }
    }

}
