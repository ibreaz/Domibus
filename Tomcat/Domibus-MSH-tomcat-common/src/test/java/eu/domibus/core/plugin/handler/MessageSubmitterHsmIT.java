package eu.domibus.core.plugin.handler;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.MessageEvent;
import eu.domibus.common.MessageSendSuccessEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.common.PayloadSubmittedEvent;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.ebms3.sender.client.DispatchClientProvider;
import eu.domibus.core.certificate.CertificateValidityPeriodFailureFinder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.MessagesLogServiceImpl;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SubmissionUtil;
import eu.domibus.test.common.pkcs11.MockPkcs11Provider;
import jakarta.xml.soap.SOAPMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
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
@WireMockTest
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
    DispatchClientProvider dispatchClientProvider;

    @Autowired
    SecurityProfileService securityProfileService;

    @Autowired
    CertificateValidityPeriodFailureFinder certificateValidityPeriodFailureFinder;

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
    void messageSendSuccessWithHsmVerifyingSenderCertificateAndSigning(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        //given
        Object savedJmsManagerField = itTestsService.modifyJmsManagerToSubmitUserMessage();

        String as4Response = getAS4Response("validAS4Response.xml");
        stubFor(post(urlEqualTo("/domibus/services/msh"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/soap+xml")
                        .withBody(as4Response)));

        uploadPMode(wmRuntimeInfo.getHttpPort());

        when(reliabilityChecker.check(anyString(), any(SOAPMessage.class), any(SOAPMessage.class), any(ResponseResult.class), any(Reliability.class)))
                .thenReturn(ReliabilityChecker.CheckResult.OK);

        //delegate the mock MSHDispatcher to a real instance so CXF/WSS4J signing executes
        MSHDispatcher realDispatcher = new MSHDispatcher();
        ReflectionTestUtils.setField(realDispatcher, "dispatchClientProvider", dispatchClientProvider);
        ReflectionTestUtils.setField(realDispatcher, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(realDispatcher, "domainContextProvider", domainContextProvider);
        ReflectionTestUtils.setField(realDispatcher, "securityProfileService", securityProfileService);
        ReflectionTestUtils.setField(realDispatcher, "certificateValidityPeriodFailureFinder", certificateValidityPeriodFailureFinder);
        doAnswer(invoc -> realDispatcher.dispatch(
                    invoc.getArgument(0), invoc.getArgument(1), invoc.getArgument(2),
                    invoc.getArgument(3), invoc.getArgument(4), invoc.getArgument(5)
                )
        ).when(mshDispatcher).dispatch(any(), anyString(), anyBoolean(), any(), any(), anyString());

        Submission submission = submissionUtil.createSubmission();
        //when
        final String messageId = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME).getAs4MessageId();

        //then: WireMock received a signed SOAP message using the HSM keystore's blue_gw certificate
        verify(1, postRequestedFor(urlEqualTo("/domibus/services/msh"))
                .withRequestBody(containing("ds:Signature"))
                .withRequestBody(containing("ds:SignatureValue"))
                .withRequestBody(containing("CN=blue_gw")));

        // cleanup
        Mockito.reset(mshDispatcher);
        itTestsService.resetBackJmsManager(savedJmsManagerField);
        itTestsService.deleteAllMessages(messageId);
    }

}
