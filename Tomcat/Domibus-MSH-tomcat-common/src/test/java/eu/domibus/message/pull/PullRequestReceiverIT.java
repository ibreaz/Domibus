package eu.domibus.message.pull;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ebms3.model.ObjectFactory;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.model.MessageState;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.MessageType;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.ChainCertificateInvalidException;
import eu.domibus.api.util.DateUtil;
import eu.domibus.common.dao.UserMessageLogDaoIT;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.cxf.DomibusBus;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.ebms3.receiver.interceptor.CheckEBMSHeaderInterceptor;
import eu.domibus.core.ebms3.receiver.policy.SetPolicyOutInterceptorServer;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.SoapService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.pull.MessagingLock;
import eu.domibus.core.message.pull.MessagingLockDao;
import eu.domibus.core.message.pull.PullReceiptMatcher;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.SoapSampleUtil;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.ws.BindingType;
import jakarta.xml.ws.Dispatch;
import jakarta.xml.ws.Endpoint;
import jakarta.xml.ws.Provider;
import jakarta.xml.ws.Service;
import jakarta.xml.ws.ServiceMode;
import jakarta.xml.ws.WebServiceException;
import jakarta.xml.ws.WebServiceProvider;
import jakarta.xml.ws.soap.SOAPBinding;
import jakarta.xml.ws.soap.SOAPFaultException;
import org.apache.cxf.binding.soap.Soap12;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.jaxws.DispatchImpl;
import org.apache.cxf.jaxws.EndpointImpl;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.transport.local.LocalTransportFactory;
import org.apache.cxf.transport.local.LocalConduit;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JOutInterceptor;
import org.apache.cxf.ws.security.SecurityConstants;
import org.apache.cxf.ws.security.tokenstore.TokenStore;
import org.apache.wss4j.common.ConfigurationConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;

import javax.xml.namespace.QName;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EBMS3_SOAP_BODY_VALIDATION_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEYSTORE_LOCATION;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PullRequestReceiverIT extends AbstractTomcatTestIT {
    private final static DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageLogDaoIT.class);
    public static final String PULL_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull";
    private String messageOneId;

    @Autowired
    protected UserMessageLogDao userMessageLogDao;

    @Autowired
    protected PartInfoDao partInfoDao;

    @Autowired
    protected SoapUtil soapUtil;

    @Autowired
    protected SoapSampleUtil soapSampleUtil;

    @Autowired
    protected ReliabilityChecker reliabilityChecker;

    @Autowired
    protected MessagingLockDao messagingLockDao;

    @Autowired
    protected DateUtil dateUtil;

    @Autowired
    protected SoapService soapService;

    @Autowired
    private EbMS3MessageBuilder messageBuilder;

    @Autowired
    protected SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    protected MSHWebservice mshWebserviceTest;

    @Autowired
    protected SetPolicyOutInterceptorServer setPolicyOutInterceptorServer;

    @Autowired
    private DomibusBus bus;

    @Autowired
    @Qualifier("msh")
    private Endpoint mshEndpoint;

    @Autowired
    @Qualifier("wss4JOutInterceptor")
    private WSS4JOutInterceptor wss4JOutInterceptor;

    @Autowired
    @Qualifier("wss4JInInterceptor")
    private WSS4JInInterceptor wss4JInInterceptor;

    @Autowired
    private SecurityProfileHelper securityProfileHelper;

    @Autowired
    private MultiDomainCryptoService multiDomainCryptoService;

    @Spy
    private ExchangeImpl exchange;
    private UserMessageLog userMessageLog;
    private long entityId;
    private byte[] originalPMode;
    private String originalProfilesActive;
    private String originalSkiEnabled;
    private String originalBstEnabled;

    @BeforeEach
    public void setup() throws Exception {
        var currentPMode = pModeProvider.getCurrentPmode();
        originalPMode = currentPMode == null ? null : pModeProvider.getPModeFile(currentPMode.getId());
        originalProfilesActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalSkiEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_ski.enabled");
        originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        deleteAllMessages();

        uploadPMode();
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);
        messageOneId = "msg1-" + randomUUID();

        LOG.putMDC(DomibusLogger.MDC_USER, "test_user");

        //prepare message to be pulled
        userMessageLog = itTestsService.submitMessage(messageOneId, PULL_MPC, true);
        assertEquals(MessageStatus.READY_TO_PULL, userMessageLog.getMessageStatus());

        entityId = userMessageLog.getEntityId();
    }

    @AfterEach
    public void tearDown() throws Exception {
        try {
            executeInTransaction(() -> messagingLockDao.delete(messageOneId));
            errorLogService.deleteErrorLogsByMessageIdInError(List.of(entityId));
            itTestsService.deleteAllMessages(messageOneId);
        } finally {
            try {
                domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
                domibusPropertyProvider.setProperty("domibus.security.profile.rsa_ski.enabled", originalSkiEnabled);
                domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
                domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            } finally {
                if (originalPMode == null) {
                    deleteCurrentPMode();
                } else {
                    pModeProvider.updatePModes(originalPMode, "restore PMode after PULL receiver test");
                }
            }
        }
    }

    @Test
    void receivePullRequest() throws Exception {


        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

            Mockito.when(reliabilityChecker.check(Mockito.any(SOAPMessage.class), Mockito.any(SOAPMessage.class), Mockito.any(ResponseResult.class), Mockito.any(Reliability.class), Mockito.any(PullReceiptMatcher.class)))
                    .thenReturn(ReliabilityChecker.CheckResult.OK);

            itTestsService.receiveMessage("soapEnvelope-SignalMessage-receipt-pull.xml", messageOneId, false, null);
            assertEquals(MessageStatus.ACKNOWLEDGED, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());
        }


    }

    @Test
    void receivePullRequest_expired() throws Exception {


        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

            userMessageLog.setReceived(dateUtil.getDateMinutesAgo(99999999));
            userMessageLogDao.update(userMessageLog);

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            assertEquals(MessageStatus.SEND_FAILURE, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

            checkSendFailureNotificationProducer("[WAITING_FOR_CALLBACK]:Message expired");

            MessagingLock lock = messagingLockDao.getLock(messageOneId);
            assertEquals(MessageState.DEL, lock.getMessageState());
        }


    }


    @Test
    void receivePullRequest_MessagingLockExpired() throws Exception {


        int sendAttempts = 99;
        executeInTransaction(() -> {
            MessagingLock lock = messagingLockDao.getLock(messageOneId);
            lock.setSendAttempts(sendAttempts);
            messagingLockDao.save(lock);
        });

        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            assertEquals(MessageStatus.SEND_FAILURE, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

            checkSendFailureNotificationProducer("Message expired on pull request for initiator [domibus-red] and mpc [http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull]. Reason: [Maximum number of attempts to send the message has been reached:[" + sendAttempts + "]]");
        }


    }

    @Test
    void receivePullRequest_PULL_FAILED() throws Exception {
        int sendAttempts = 1000;
        userMessageLog.setSendAttempts(sendAttempts);
        userMessageLogDao.update(userMessageLog);

        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage(exchange));

            Mockito.lenient().when(exchange.put(MSHDispatcher.MESSAGE_TYPE_OUT, MessageType.USER_MESSAGE)).thenThrow(new IllegalArgumentException("TEST"));

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            assertEquals(MessageStatus.SEND_FAILURE, userMessageLogDao.getMessageStatusById(messageOneId));

            checkSendFailureNotificationProducer("[PULL_REQUEST]: Message has no more attempt, it has been pulled [" + (sendAttempts + 2) + "] times");

            MessagingLock lock = messagingLockDao.getLock(messageOneId);
            assertEquals(MessageState.DEL, lock.getMessageState());
        }
    }

    @Test
    void receivePullRequest_ABORT_ChainCertificateInvalidException() throws Exception {


        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage(exchange));

            Mockito.lenient().when(exchange.put(MSHDispatcher.MESSAGE_TYPE_OUT, MessageType.USER_MESSAGE)).thenThrow(new ChainCertificateInvalidException(DomibusCoreErrorCode.DOM_001, "TEST"));

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            assertEquals(MessageStatus.SEND_FAILURE, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

            checkSendFailureNotificationProducer("[PULL_REQUEST]:Message aborted by reliability check. Increased send attempts to [1]");

            MessagingLock lock = messagingLockDao.getLock(messageOneId);
            assertEquals(MessageState.DEL, lock.getMessageState());
        }


    }

    @Test
    void receivePullRequest_PULL_FAILED_reset() throws Exception {


        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

            Mockito.when(reliabilityChecker.check(Mockito.any(SOAPMessage.class), Mockito.any(SOAPMessage.class), Mockito.any(ResponseResult.class), Mockito.any(Reliability.class), Mockito.any(PullReceiptMatcher.class)))
                    .thenReturn(ReliabilityChecker.CheckResult.PULL_FAILED);

            itTestsService.receiveMessage("soapEnvelope-SignalMessage-receipt-pull.xml", messageOneId, false, null);
            assertEquals(MessageStatus.READY_TO_PULL, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());
        }


    }

    @Test
    void receivePullRequest_PULL_FAILED_failed() throws Exception {


        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            UserMessageLog byEntityId = userMessageLogDao.findByEntityId(userMessageLog.getEntityId());
            assertEquals(MessageStatus.WAITING_FOR_RECEIPT, byEntityId.getMessageStatus());

            int sendAttempts = 99;
            byEntityId.setSendAttempts(sendAttempts);
            userMessageLogDao.update(byEntityId);

            Mockito.when(reliabilityChecker.check(Mockito.any(SOAPMessage.class), Mockito.any(SOAPMessage.class), Mockito.any(ResponseResult.class), Mockito.any(Reliability.class), Mockito.any(PullReceiptMatcher.class)))
                    .thenReturn(ReliabilityChecker.CheckResult.PULL_FAILED);

            itTestsService.receiveMessage("soapEnvelope-SignalMessage-receipt-pull.xml", messageOneId, false, null);
            assertEquals(MessageStatus.SEND_FAILURE, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

            checkSendFailureNotificationProducer("[PULL_RECEIPT]: has no more attempt, it has been pulled [" + (sendAttempts + 1) + "] times");
        }


    }

    @Test
    void sendPullRequest() throws Exception {

        try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            //We mock the PhaseInterceptorChain GetMessage because we are not passing the message into the interceptors
            mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

            itTestsService.receiveMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, false, null);
            assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

            Mockito.when(reliabilityChecker.check(Mockito.any(SOAPMessage.class), Mockito.any(SOAPMessage.class), Mockito.any(ResponseResult.class), Mockito.any(Reliability.class), Mockito.any(PullReceiptMatcher.class)))
                    .thenReturn(ReliabilityChecker.CheckResult.OK);

            itTestsService.receiveMessage("soapEnvelope-SignalMessage-receipt-pull.xml", messageOneId, false, null);
            assertEquals(MessageStatus.ACKNOWLEDGED, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

        }


    }

    @Test
    void receivePullRequest_whenMatchingSecurityProfileDefinedOnPartyOverridingLeg() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_ski\"");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        toReplace.put("endpoint=\"http://localhost:8080/domibus/services/msh\"",
                "endpoint=\"http://localhost:8080/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        try {
            enableSecurityProfiles();
            try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
                mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

                receivePullRequestWithExtractedSecurityProfileMetadata("soapEnvelope-PullRequest-defaultTemplate.xml");
                assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());

                Mockito.when(reliabilityChecker.check(Mockito.any(SOAPMessage.class), Mockito.any(SOAPMessage.class), Mockito.any(ResponseResult.class), Mockito.any(Reliability.class), Mockito.any(PullReceiptMatcher.class)))
                        .thenReturn(ReliabilityChecker.CheckResult.OK);

                itTestsService.receiveMessage("soapEnvelope-SignalMessage-receipt-pull.xml", messageOneId, false, null);
                assertEquals(MessageStatus.ACKNOWLEDGED, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());
            }
        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    void receivePullRequest_whenNotMatchingSecurityProfileDefinedOnPartyOverridingLeg() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_bst\"");
        toReplace.put("endpoint=\"http://localhost:8080/domibus/services/msh\"",
                "endpoint=\"http://localhost:8080/domibus/services/msh\" securityProfile=\"rsa_ski\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        try {
            enableSecurityProfiles();
            try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
                mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapUtil.getSimpleSoapMessage());

                Assertions.assertThrows(WebServiceException.class,
                        () -> receivePullRequestWithExtractedSecurityProfileMetadata("soapEnvelope-PullRequest-defaultTemplate.xml"));
                assertEquals(MessageStatus.READY_TO_PULL, userMessageLogDao.findByEntityId(userMessageLog.getEntityId()).getMessageStatus());
            }
        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    void receivePullRequest_whenProfileMatchesResponderAndDiffersFromInitiator() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa\"");
        toReplace.put("endpoint=\"http://localhost:8080/domibus/services/msh\"",
                "endpoint=\"http://localhost:8080/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        try {
            enableSecurityProfiles();

            SOAPMessage request = soapSampleUtil.createSOAPMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, null, false);
            var metadata = soapService.getMessageWithSecurityProfileMetadata(request.getSOAPPart().getEnvelope());
            request.setProperty(DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA, metadata);
            Assertions.assertEquals("rsa_bst", securityProfileProvider.determineSecurityProfile(metadata.getSecurityProfileMetadata()).getCode());
            Assertions.assertEquals("rsa_bst", securityProfileProvider.getSecurityProfileConfigurationForSending(
                    pModeProvider.getLegConfigurationByName("pullTestcase1tc1Action"),
                    pModeProvider.getPartyByName("blue_gw")).getSecurityProfile().getCode());

            var requestContext = soapUtil.getSimpleSoapMessage();
            requestContext.getExchange().put(PModeConstants.SECURITY_PROFILE_CONFIGURATION,
                    securityProfileProvider.getSecurityProfileConfiguration("rsa_bst"));
            try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
                mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(requestContext);

                Assertions.assertDoesNotThrow(() -> mshWebserviceTest.invoke(request),
                        "A PullRequest matching its responder blue_gw must not be rejected using the initiator red_gw profile");
                assertEquals(MessageStatus.WAITING_FOR_RECEIPT, userMessageLogDao.findByEntityId(entityId).getMessageStatus());
                SecurityProfileConfiguration responseProfile = (SecurityProfileConfiguration) requestContext.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
                assertEquals("rsa", responseProfile.getSecurityProfile().getCode());
                MessageExchangeConfiguration responseExchangeConfig = MessageExchangeConfiguration.fromPmodeKey(
                        (String) requestContext.getExchange().get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY));
                assertEquals("blue_gw", responseExchangeConfig.getSenderParty());
                assertEquals("red_gw", responseExchangeConfig.getReceiverParty());
                assertEquals("rsa", userMessageLogDao.findByEntityId(entityId).getSecurityProfile());
            }
        } finally {
            disableSecurityProfiles();
        }
    }

    @Test
    void receivePullRequest_whenUserMessageValidationFailsKeepsResponderExchangeConfiguration(@TempDir Path tempDir) throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa\"");
        toReplace.put("endpoint=\"http://localhost:8080/domibus/services/msh\"",
                "endpoint=\"http://localhost:8080/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        executeInTransaction(() -> {
            var partInfo = partInfoDao.findPartInfoByUserMessageEntityId(entityId).get(0);
            partInfo.setInBody(true);
            partInfoDao.update(partInfo);
        });

        var currentDomain = domainContextProvider.getCurrentDomain();
        String originalSoapBodyValidation = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_EBMS3_SOAP_BODY_VALIDATION_ENABLED);
        try {
            domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_EBMS3_SOAP_BODY_VALIDATION_ENABLED, true);
            enableSecurityProfiles();

            SOAPMessage request = soapSampleUtil.createSOAPMessage("soapEnvelope-PullRequest-defaultTemplate.xml", null, null, false);
            var metadata = soapService.getMessageWithSecurityProfileMetadata(request.getSOAPPart().getEnvelope());
            request.setProperty(DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA, metadata);

            var requestContext = soapUtil.getSimpleSoapMessage();
            SecurityProfileConfiguration responderConfiguration = securityProfileProvider.getSecurityProfileConfiguration("rsa_bst")
                    .copy()
                    .signaturePrivateKeyAlias("blue_gw_rsa_sign")
                    .encryptionOutEncryptionParts("{}cid:Attachments;{Content}{http://www.w3.org/2003/05/soap-envelope}Body;");
            requestContext.getExchange().put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, responderConfiguration);
            SOAPMessage response;
            try (MockedStatic<PhaseInterceptorChain> mockedStatic = Mockito.mockStatic(PhaseInterceptorChain.class)) {
                mockedStatic.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(requestContext);

                response = mshWebserviceTest.invoke(request);
                Assertions.assertTrue(response.getSOAPBody().hasFault());
                Assertions.assertSame(responderConfiguration, requestContext.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION));
                Assertions.assertNull(requestContext.getExchange().get(MSHDispatcher.MESSAGE_TYPE_OUT));
                Assertions.assertNull(requestContext.getExchange().get(MSHDispatcher.MESSAGE_HAS_ATTACHMENTS));
                assertEquals(new MessageExchangeConfiguration(null, "red_gw", "blue_gw", null, null, null).getPmodeKey(),
                        requestContext.getExchange().get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY));

                SoapMessage outgoingFaultMessage = new SoapMessage(Soap12.getInstance());
                outgoingFaultMessage.setExchange(requestContext.getExchange());
                outgoingFaultMessage.setContent(SOAPMessage.class, response);
                setPolicyOutInterceptorServer.handleMessage(outgoingFaultMessage);
                assertEquals("red_gw_rsa_bst_encrypt", outgoingFaultMessage.get(ConfigurationConstants.ENCRYPTION_USER));
            }
            assertPullErrorEncryptedForInitiator(request, response, requestContext, responderConfiguration, tempDir);
        } finally {
            disableSecurityProfiles();
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_EBMS3_SOAP_BODY_VALIDATION_ENABLED, originalSoapBodyValidation);
        }
    }

    private void assertPullErrorEncryptedForInitiator(SOAPMessage request, SOAPMessage response, SoapMessage requestContext,
                                                     SecurityProfileConfiguration responderConfiguration, Path tempDir) throws Exception {
        String expectedReason = response.getSOAPBody().getFault().getFaultString();
        // The temporary endpoints exercise response security. Build a fresh request exactly as PullRequestSender does,
        // preserving its ebMS header and client trust context without replaying the fixture's old WS-Security header.
        SOAPMessage clientRequest = messageBuilder.buildSOAPMessage(soapService.getMessageWithSecurityProfileMetadata(
                request.getSOAPPart().getEnvelope()).getEbms3Messaging().getSignalMessage(), null);
        String address = "local://pull-error-" + randomUUID();
        EndpointImpl endpoint = new EndpointImpl(bus, new PullErrorResponseProvider(response, requestContext.getExchange()));
        endpoint.setTransportId(LocalTransportFactory.TRANSPORT_ID);
        endpoint.setProperties(createIsolatedEndpointProperties());
        endpoint.setInInterceptors(List.of(new CheckEBMSHeaderInterceptor()));
        endpoint.setOutInterceptors(List.of(setPolicyOutInterceptorServer, wss4JOutInterceptor));
        SOAPMessage encryptedResponse;
        try {
            endpoint.publish(address);
            Dispatch<SOAPMessage> captureClient = createPullErrorClient(address);
            var captureCxfClient = ((DispatchImpl<SOAPMessage>) captureClient).getClient();
            try {
                // Observe ciphertext here; verify it below using only the initiator's key.
                captureCxfClient.getInInterceptors().add(new RawResponseHeadersInterceptor());
                encryptedResponse = captureClient.invoke(clientRequest);
            } finally {
                captureCxfClient.destroy();
            }
        } finally {
            endpoint.stop();
        }
        assertEquals(1, encryptedResponse.getSOAPBody().getElementsByTagNameNS("http://www.w3.org/2001/04/xmlenc#", "EncryptedData").getLength());
        assertEquals(1, encryptedResponse.getSOAPHeader().getElementsByTagNameNS("http://www.w3.org/2000/09/xmldsig#", "Signature").getLength());
        Assertions.assertFalse(encryptedResponse.getSOAPBody().hasFault());
        assertEquals(0, encryptedResponse.countAttachments());
        ByteArrayOutputStream wireBytes = new ByteArrayOutputStream();
        encryptedResponse.writeTo(wireBytes);

        var currentDomain = domainContextProvider.getCurrentDomain();
        String originalKeystore = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_SECURITY_KEYSTORE_LOCATION);
        String decryptAliasProperty = "domibus.security.profile.rsa.key.private.decrypt.alias";
        String originalDecryptAlias = domibusPropertyProvider.getProperty(decryptAliasProperty);
        try {
            Path initiatorKeystore = createInitiatorOnlyKeystore(tempDir);
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_SECURITY_KEYSTORE_LOCATION, initiatorKeystore.toString());
            domibusPropertyProvider.setProperty(decryptAliasProperty, "red_gw_rsa_decrypt");
            multiDomainCryptoService.resetKeyStore(currentDomain);

            SOAPMessage wireCopy = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL)
                    .createMessage(null, new ByteArrayInputStream(wireBytes.toByteArray()));
            EndpointImpl replayEndpoint = new EndpointImpl(bus, new PullErrorResponseProvider(wireCopy, Map.of()));
            replayEndpoint.setTransportId(LocalTransportFactory.TRANSPORT_ID);
            replayEndpoint.setInInterceptors(List.of(new CheckEBMSHeaderInterceptor()));
            String replayAddress = "local://pull-error-replay-" + randomUUID();
            try {
                replayEndpoint.publish(replayAddress);
                Dispatch<SOAPMessage> verificationClient = createPullErrorClient(replayAddress);
                var verificationCxfClient = ((DispatchImpl<SOAPMessage>) verificationClient).getClient();
                try {
                    verificationCxfClient.getEndpoint().putAll(createIsolatedEndpointProperties());
                    verificationCxfClient.getInInterceptors().add(new AbstractSoapInterceptor(Phase.RECEIVE) {
                        @Override
                        public void handleMessage(SoapMessage message) {
                            securityProfileHelper.getIncomingSecurityConfigurationAsMap(responderConfiguration, true)
                                    .forEach(message::put);
                        }
                    });
                    verificationCxfClient.getInInterceptors().add(new CheckEBMSHeaderInterceptor());
                    verificationCxfClient.getInInterceptors().add(wss4JInInterceptor);
                    SOAPFaultException decryptedFault = Assertions.assertThrows(SOAPFaultException.class,
                            () -> verificationClient.invoke(clientRequest));
                    assertEquals(expectedReason, decryptedFault.getFault().getFaultString());
                } finally {
                    verificationCxfClient.destroy();
                }
            } finally {
                replayEndpoint.stop();
            }
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_SECURITY_KEYSTORE_LOCATION, originalKeystore);
            domibusPropertyProvider.setProperty(decryptAliasProperty, originalDecryptAlias);
            multiDomainCryptoService.resetKeyStore(currentDomain);
        }
        TokenStore sharedTokenStore = (TokenStore) mshEndpoint.getProperties().get(SecurityConstants.TOKEN_STORE_CACHE_INSTANCE);
        Assertions.assertNull(sharedTokenStore.getToken("pull-error-cleanup-probe-" + randomUUID()));
    }

    private Map<String, Object> createIsolatedEndpointProperties() {
        Map<String, Object> properties = new HashMap<>(mshEndpoint.getProperties());
        // CXF closes endpoint-owned caches on stop; never give a temporary endpoint the shared Spring TokenStore.
        properties.remove(SecurityConstants.TOKEN_STORE_CACHE_INSTANCE);
        return properties;
    }

    private Dispatch<SOAPMessage> createPullErrorClient(String address) {
        QName serviceName = new QName("urn:domibus:test:pull-error", "PullErrorService");
        QName portName = new QName("urn:domibus:test:pull-error", "PullErrorPort");
        Service service = Service.create(serviceName);
        service.addPort(portName, SOAPBinding.SOAP12HTTP_BINDING, address);
        Dispatch<SOAPMessage> client = service.createDispatch(portName, SOAPMessage.class, Service.Mode.MESSAGE);
        // Use CXF's synchronous local transport to retain the authenticated test domain context.
        client.getRequestContext().put(LocalConduit.DIRECT_DISPATCH, true);
        return client;
    }

    private Path createInitiatorOnlyKeystore(Path tempDir) throws Exception {
        char[] password = "test123".toCharArray();
        KeyStore source = KeyStore.getInstance("PKCS12");
        try (InputStream input = new ClassPathResource("domains/default/keystores/gateway_keystore.p12").getInputStream()) {
            source.load(input, password);
        }
        KeyStore initiatorOnly = KeyStore.getInstance("PKCS12");
        initiatorOnly.load(null, password);
        initiatorOnly.setKeyEntry("red_gw_rsa_decrypt", source.getKey("red_gw", password), password, source.getCertificateChain("red_gw"));
        assertEquals(1, initiatorOnly.size());
        Path path = tempDir.resolve("initiator-only.p12");
        try (OutputStream output = Files.newOutputStream(path)) {
            initiatorOnly.store(output, password);
        }
        return path;
    }

    @WebServiceProvider
    @ServiceMode(Service.Mode.MESSAGE)
    @BindingType(SOAPBinding.SOAP12HTTP_BINDING)
    public static class PullErrorResponseProvider implements Provider<SOAPMessage> {
        private final SOAPMessage response;
        private final Map<String, Object> responseContext;

        PullErrorResponseProvider(SOAPMessage response, Map<String, Object> responseContext) {
            this.response = response;
            this.responseContext = new HashMap<>(responseContext);
        }

        @Override
        public SOAPMessage invoke(SOAPMessage request) {
            PhaseInterceptorChain.getCurrentMessage().getExchange().putAll(responseContext);
            return response;
        }
    }

    private static class RawResponseHeadersInterceptor extends AbstractSoapInterceptor {
        RawResponseHeadersInterceptor() {
            super(Phase.PRE_PROTOCOL);
        }

        @Override
        public Set<QName> getUnderstoodHeaders() {
            return Set.of(ObjectFactory._Messaging_QNAME,
                    new QName("http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd", "Security"));
        }

        @Override
        public void handleMessage(SoapMessage message) {
            // Keep the response encrypted for inspection before replaying it through WSS4J.
        }
    }

    private SOAPMessage receivePullRequestWithExtractedSecurityProfileMetadata(String filename) throws Exception {
        SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage(filename, null, null, false);
        soapMessage.setProperty(DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA,
                soapService.getMessageWithSecurityProfileMetadata(soapMessage.getSOAPPart().getEnvelope()));
        return mshWebserviceTest.invoke(soapMessage);
    }

    private void enableSecurityProfiles() {
        var currentDomain = domainContextProvider.getCurrentDomain();
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", true);
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", true);
        domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
    }

    private void disableSecurityProfiles() {
        var currentDomain = domainContextProvider.getCurrentDomain();
        domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", false);
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", false);
    }

}
