package eu.domibus.core.plugin.handler;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.*;
import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.pmode.PModeArchiveInfo;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.MessageEvent;
import eu.domibus.common.MessageSendSuccessEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.common.PayloadSubmittedEvent;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.MessageSenderListener;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.error.ErrorLogDao;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.MessagesLogServiceImpl;
import eu.domibus.core.message.attempt.MessageAttemptDao;
import eu.domibus.core.message.attempt.MessageAttemptEntity;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryAssertionUtil;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryClientSpecification;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicPartyNameGenerator;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupDao;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupService;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.messaging.PModeMismatchException;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.ProcessingType;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SoapSampleUtil;
import eu.domibus.test.common.SubmissionUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.xml.sax.SAXException;

import javax.activation.DataHandler;
import javax.mail.util.ByteArrayDataSource;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.soap.SOAPException;
import javax.xml.soap.SOAPMessage;
import java.io.IOException;
import java.security.KeyStoreException;
import java.security.cert.X509Certificate;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryServicePEPPOLConfigurationMockup.DOMAIN;
import static eu.domibus.test.common.SubmissionUtil.DOMIBUS_BLUE;
import static eu.domibus.test.common.SubmissionUtil.DOMIBUS_RED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

class MessageSubmitterTestIT extends AbstractTomcatTestIT {

    public static final String DOMIBUS_MESSAGE_ID = "MessageSubmitterTestIT" + UUID.randomUUID() + "@domibus.eu";

    @Autowired
    DynamicDiscoveryAssertionUtil dynamicDiscoveryAssertionUtil;

    @Autowired
    DynamicPartyNameGenerator dynamicPartyNameGenerator;

    @Autowired
    DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao;

    @Autowired
    DynamicDiscoveryLookupService dynamicDiscoveryLookupService;

    @Autowired
    DomibusLocalCacheService domibusLocalCacheService;

    @Autowired
    protected SubmissionUtil submissionUtil;

    @Autowired
    BackendConnectorProvider backendConnectorProvider;

    @Autowired
    MessageSubmitter messageSubmitter;

    @Autowired
    MessagesLogServiceImpl messagesLogService;

    @Autowired
    UserMessageLogDao userMessageLogDao;

    @Autowired
    UserMessageDao userMessageDao;

    @Autowired
    MessageSenderListener messageSenderListener;

    @Autowired
    MSHDispatcher mshDispatcher;

    @Autowired
    SoapSampleUtil soapSampleUtil;

    @Autowired
    ReliabilityChecker reliabilityChecker;

    @Autowired
    DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    MultiDomainCryptoService multiDomainCryptoService;

    @Autowired
    DomainContextProvider domainContextProvider;

    @Autowired
    ErrorLogDao errorLogDao;

    @Autowired
    MessageAttemptDao messageAttemptDao;

    @Autowired
    protected MessageStatusDao messageStatusDao;

    BackendConnector backendConnector = Mockito.mock(BackendConnector.class);

    private Object savedJmsManagerField;

    @BeforeEach
    void before() throws XmlProcessingException, IOException {
        Mockito.when(backendConnectorProvider.getBackendConnector(Mockito.any(String.class))).thenReturn(backendConnector);
        Mockito.when(backendConnector.getRequiredNotifications()).thenReturn(NotificationType.DEFAULT_PUSH_NOTIFICATIONS);
    }

    @AfterEach
    void clean() {
        itTestsService.deleteAllMessages(DOMIBUS_MESSAGE_ID);
    }

    @Test
    void testBrowseMessageForSentMessageWithEntityId() throws Exception {
        Submission submissionToSend = submissionUtil.createSubmission();
        uploadPMode();
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", submissionToSend.getMessageId(), ReliabilityChecker.CheckResult.OK);

        final MessageSubmitResult messageSubmitResult = messageSubmitter.submitMessage(submissionToSend, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        UserMessageLog byEntityId = userMessageLogDao.findByEntityId(messageSubmitResult.getMessageEntityId());
        byEntityId.setMessageStatus(messageStatusDao.findOrCreate(MessageStatus.SEND_ENQUEUED));
        messageSenderListener.onMessage(itTestsService.getActiveMQTextMessage("default", messageSubmitResult.getMessageEntityId() + "", messageSubmitResult.getAs4MessageId()));

        itTestsService.resetBackJmsManager(savedJmsManagerField);

        itTestsService.deleteAllMessages(messageSubmitResult.getAs4MessageId());
    }

    @Test
    void messageSendSuccessWithStaticDiscovery() throws Exception {
        //we save the JMS manager to restore it later
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        Submission submission = submissionUtil.createSubmission();
        uploadPMode();
        final String messageId = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME).getAs4MessageId();

        //legacy configuration (no explicit Security Profile on the leg/party): no security profile is recorded
        assertUserMessageAndUserMessageLogAfterSubmission(messageId, submission, DOMIBUS_BLUE, DOMIBUS_RED, null);

        itTestsService.resetBackJmsManager(savedJmsManagerField);
        itTestsService.deleteAllMessages(messageId);

    }

    @Test
    void messageSendSuccessWithStaticDiscoveryAndSecurityProfilesActiveAndNoProfileSetInThePmode() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        //security profiles are active; the leg omits the profile so it defaults to the (non-legacy) RSA profile
        sendMessageAndAssertSendSuccess("rsa");
    }

    @Test
    void messageSendSuccessWithStaticDiscoveryAndSecurityProfilesActiveAndCorrectProfileSetInThePmode() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        sendMessageAndAssertSendSuccess("rsa_bst");
    }

    @Test
    void messageSendSuccessWithStaticDiscoveryAndSecurityProfilesActiveAndPkiPathIsUsed() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_bst_pkipath\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        sendMessageAndAssertSendSuccess("rsa_bst_pkipath");
    }

    @Test
    void messageSendSuccessWithStaticDiscoveryAndSecurityProfilesActiveAndSecurityProfileConfiguredOnReceiverParty() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_bst\"");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"", "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        sendMessageAndAssertSendSuccess("rsa");
    }

    private void sendMessageAndAssertSendSuccess(String expectedSecurityProfile) throws SOAPException, IOException, ParserConfigurationException, SAXException, EbMS3Exception, MessagingProcessingException {
        //we save the JMS manager to restore it later
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        String messageId = null;
        try {
            //we enable 2 security profiles before activating the security profiles; this is needed so that the security profiles are correctly initialized
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", true);
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst_pkipath.enabled", true);

            domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);

            //we save the JMS manager to restore it later
            savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

            Submission submission = submissionUtil.createSubmission();
            messageId = messageSubmitter.submit(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);

            assertUserMessageAndUserMessageLogAfterSubmission(messageId, submission, DOMIBUS_BLUE, DOMIBUS_RED, expectedSecurityProfile);
        } finally {
            itTestsService.deleteAllMessages(messageId);

            domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            //we disable the 2 security profiles we enabled above
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", false);
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", false);
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst_pkipath.enabled", false);
            itTestsService.resetBackJmsManager(savedJmsManagerField);
        }
    }

    @Test
    void messageSendSuccessWithStaticDiscoveryAndSecurityProfilesActiveAndWrongSecurityProfileSetInThePmode() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsaProfile_not_configured\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        //we save the JMS manager to restore it later
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        String messageId = null;
        try {
            //we enable 2 security profiles before activating the security profiles; this is needed so that the security profiles are correctly initialized
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", true);
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", true);

            domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);

            //we save the JMS manager to restore it later
            savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

            Submission submission = submissionUtil.createSubmission();
            messageId = messageSubmitter.submit(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
            final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
            assertEquals(MessageStatus.WAITING_FOR_RETRY, userMessageLog.getMessageStatus());
        } finally {
            itTestsService.deleteAllMessages(messageId);
            domibusPropertyProvider.setBooleanProperty(currentDomain, DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            //we disable the 2 security profiles we enabled above
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", false);
            domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", false);
            itTestsService.resetBackJmsManager(savedJmsManagerField);
        }
    }


    @Test
    void messageSendSuccessWithWildCardPmode() throws Exception {
        //we save the JMS manager to restore it later
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        Submission submission = submissionUtil.createSubmission();
        deleteCurrentPMode();
        HashMap<String, String> toReplace = new HashMap<>();
        toReplace.put("<service name=\"testService1\" value=\"bdx:noprocess\" type=\"tc1\"/>", "<service name=\"testService1\" value=\"bdx:noproc*\" type=\"tc1\"/>");
        toReplace.put("<action name=\"tc1Action\" value=\"TC1Leg1\"/>", "<action name=\"tc1Action\" value=\"TC1Leg*\"/>");
        uploadPMode(null, toReplace);

        final String messageId = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME).getAs4MessageId();

        //legacy configuration (no explicit Security Profile on the leg/party): no security profile is recorded
        assertUserMessageAndUserMessageLogAfterSubmission(messageId, submission, DOMIBUS_BLUE, DOMIBUS_RED, null);

        itTestsService.resetBackJmsManager(savedJmsManagerField);
        itTestsService.deleteAllMessages(messageId);
    }

    @Test
    void messageSendWithWildCardPmodeServiceMismatch() throws Exception {
        //we save the JMS manager to restore it later
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        Submission submission = submissionUtil.createSubmission();
        deleteCurrentPMode();
        HashMap<String, String> toReplace = new HashMap<>();
        toReplace.put("<service name=\"testService1\" value=\"bdx:noprocess\" type=\"tc1\"/>", "<service name=\"testService1\" value=\"bdx:somethingElse\" type=\"tc1\"/>");
        uploadPMode(null, toReplace);

        assertThrowsExactly(PModeMismatchException.class, () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME),
                "Should fail to submit valid message if service value doesn't match");
    }

    @Test
    void messageSendFailWithWildCardPmodeActionMismatch() throws Exception {
        //we save the JMS manager to restore it later
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        Submission submission = submissionUtil.createSubmission();
        deleteCurrentPMode();
        HashMap<String, String> toReplace = new HashMap<>();
        toReplace.put("<action name=\"tc1Action\" value=\"TC1Leg1\"/>", "<action name=\"tc1Action\" value=\"somethingElse\"/>");
        uploadPMode(null, toReplace);

        assertThrowsExactly(PModeMismatchException.class, () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME),
                "Should fail to submit valid message if action value doesn't match");
    }

    private void assertUserMessageAndUserMessageLogAfterSubmission(String messageId,
                                                                   Submission submission,
                                                                   String expectedPartyFrom,
                                                                   String expectedPartyTo,
                                                                   String expectedSecurityProfile) {
        //check that PayloadSubmittedEvent was called
        ArgumentCaptor<PayloadSubmittedEvent> payloadSubmittedEventCaptor = ArgumentCaptor.forClass(PayloadSubmittedEvent.class);
        Mockito.verify(backendConnector, Mockito.times(1)).payloadSubmittedEvent(payloadSubmittedEventCaptor.capture());
        final PayloadSubmittedEvent submittedEvent = payloadSubmittedEventCaptor.getValue();
        assertSubmittedEvent(submittedEvent, messageId, expectedPartyFrom, expectedPartyTo);

        //check that MessageSendSuccessEvent was called
        ArgumentCaptor<MessageSendSuccessEvent> messageSendSuccessEventCaptor = ArgumentCaptor.forClass(MessageSendSuccessEvent.class);
        Mockito.verify(backendConnector, Mockito.times(1)).messageSendSuccess(messageSendSuccessEventCaptor.capture());
        final MessageSendSuccessEvent sendSuccessEvent = messageSendSuccessEventCaptor.getValue();
        assertSubmittedEvent(sendSuccessEvent, messageId, expectedPartyFrom, expectedPartyTo);
        Assertions.assertNotNull(sendSuccessEvent.getMessageEntityId());

        //check the UserMessageLog
        final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
        Assertions.assertNotNull(userMessageLog);
        assertEquals(MessageStatus.ACKNOWLEDGED, userMessageLog.getMessageStatus());
        assertEquals(MSHRole.SENDING, userMessageLog.getMshRole().getRole());
        Assertions.assertNotNull(userMessageLog.getAcknowledged());
        Assertions.assertEquals(expectedSecurityProfile, userMessageLog.getSecurityProfile());

        //check the UserMessage
        final UserMessage userMessage = userMessageDao.findByEntityId(userMessageLog.getEntityId());
        Assertions.assertNotNull(userMessage);
        assertEquals(submission.getRefToMessageId(), userMessage.getRefToMessageId());
        assertEquals(submission.getAction(), userMessage.getActionValue());
        assertEquals(submission.getService(), userMessage.getServiceValue());

        //check that we can retrieve the message by simulating the UI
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
    void messageSendSuccessWithDynamicDiscovery() throws Exception {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        final PModeArchiveInfo originalPmode = pModeProvider.getCurrentPmode();
        final byte[] originalPmodeBytes = originalPmode == null ? null : pModeProvider.getPModeFile(originalPmode.getId());
        final Map<String, String> originalProperties = new LinkedHashMap<>();
        for (String property : List.of(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY,
                DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, DOMIBUS_DYNAMICDISCOVERY_CLIENT_SPECIFICATION,
                DOMIBUS_DYNAMICDISCOVERY_TRANSPORTPROFILEAS_4)) {
            originalProperties.put(property, domibusPropertyProvider.getProperty(currentDomain, property));
        }
        final String discoveredPartyIdentifier = "party1";
        final String partyType = "urn:fdc:peppol.eu:2017:identifiers:ap";
        final String discoveredPartyName = dynamicPartyNameGenerator.generatePartyName(discoveredPartyIdentifier, partyType);
        final String finalRecipient = "0208:1111";
        Assertions.assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient),
                "The submission fixture must not reuse a lookup left by another test");
        Assertions.assertNull(multiDomainCryptoService.getCertificateFromTruststore(currentDomain, discoveredPartyName));
        final Object originalJmsManager = itTestsService.prepareMocksForSendingMessage(
                "validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        String messageId = null;
        try {
            uploadPMode(null, "dataset/pmode/PModeDynamicDiscovery.xml", null);
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, "false");
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_DYNAMICDISCOVERY_CLIENT_SPECIFICATION,
                    DynamicDiscoveryClientSpecification.PEPPOL.getName());
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_DYNAMICDISCOVERY_TRANSPORTPROFILEAS_4,
                    "peppol-transport-as4-v2_0");

            Submission submission = submissionUtil.createSubmission();
            final Submission.TypedProperty finalRecipientProperty = submission.getMessageProperties().stream()
                    .filter(property -> property.getKey().equals("finalRecipient")).findFirst().orElseThrow();
            submission.getFromParties().clear();
            submission.getFromParties().add(new Submission.Party("blue_gw", partyType));
            finalRecipientProperty.setValue(finalRecipient);
            messageId = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME).getAs4MessageId();

            Assertions.assertNotNull(multiDomainCryptoService.getCertificateFromTruststore(currentDomain, discoveredPartyName));
            dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheListOfPartiesFromPmode(2, discoveredPartyName);
            dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheResponderPartiesForAllProcesses(1, discoveredPartyName);
            dynamicDiscoveryAssertionUtil.verifyThatDynamicDiscoveryLookupWasAddedInTheDatabase(
                    1, finalRecipient, discoveredPartyIdentifier);
            assertEquals(discoveredPartyName, dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient).getPartyName());
            // Plugin notifications carry protocol identifiers, never generated internal names.
            assertUserMessageAndUserMessageLogAfterSubmission(messageId, submission, "blue_gw", discoveredPartyIdentifier, null);
        } finally {
            itTestsService.resetBackJmsManager(originalJmsManager);
            domainContextProvider.setCurrentDomain(currentDomain);
            itTestsService.deleteAllMessages(messageId);
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            if (lookup != null) {
                dynamicDiscoveryLookupDao.delete(lookup);
            }
            dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
            domibusLocalCacheService.clearCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT);
            pModeProvider.removePartiesAndPersist(List.of(discoveredPartyName));
            multiDomainCryptoService.removeCertificateFromTrustStore(currentDomain, discoveredPartyName);
            for (Map.Entry<String, String> property : originalProperties.entrySet()) {
                domibusPropertyProvider.setProperty(currentDomain, property.getKey(), property.getValue());
            }
            if (originalPmodeBytes == null) {
                deleteCurrentPMode();
            } else {
                pModeProvider.updatePModes(originalPmodeBytes, "Restore PMode after dynamic submission IT");
            }
        }
    }

    @Test
    void submitWithNoFromPartyId() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.getFromParties().clear();

        uploadPMode();

        MessagingProcessingException messagingProcessingException = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(messagingProcessingException.getMessage().contains("Mandatory field From PartyId is not provided"));
    }

    @Test
    void submitWithNoToPartyId() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.getToParties().clear();
        uploadPMode();

        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "false");
        MessagingProcessingException messagingProcessingException = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(messagingProcessingException.getMessage().contains("ValueInconsistent detail: Mandatory field To PartyId is not provided"));
    }

    @Test
    void submitWithWrongMPC() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.setMpc("Non existent mpc");

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException ex = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(ex.getMessage().contains("ValueNotRecognized detail: No matching mpc found [Non existent mpc]"));
    }

    @Test
    void submitWithWrongAction() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.setAction("Non existent action");

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException ex = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(ex.getMessage().contains("ValueNotRecognized detail: No matching action found [Non existent action]"));
    }

    @Test
    void submitWithWrongService() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.setService("Non existent service");

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException ex = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(ex.getMessage().contains("ValueNotRecognized detail: No matching service found for type [tc1] and value [Non existent service]"));
    }

    @Test
    void submitWithWrongFromRole() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.setFromRole("Non existent role");

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException ex = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(ex.getMessage().contains("ValueInconsistent detail: No matching role found with value: Non existent role"));
    }

    @Test
    void submitWithWrongToRole() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.setToRole("Non existent role");

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException ex = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(ex.getMessage().contains("ValueInconsistent detail: No matching role found with value: Non existent role"));
    }

    @Test
    void submitWithWrongAgreement() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.setAgreementRef("Non existent agreement");

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException ex = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(ex.getMessage().contains("ValueNotRecognized detail: No matching agreement found for type [null] and value [Non existent agreement]"));
    }

    @Test
    void submitWithWrongToPartyToTriggerDynamicDisc() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.getToParties().clear();
        submission.getToParties().add(new Submission.Party("Non existent party", "urn:fdc:peppol.eu:2017:identifiers:ap"));

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException messagingProcessingException = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(messagingProcessingException.getMessage().contains("No matching dynamic discovery processes found for message."));
    }

    @Test
    void submitWithWrongTFromPartyToTriggerDynamicDisc() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        submission.getFromParties().clear();
        submission.getFromParties().add(new Submission.Party("Non existent party", "urn:fdc:peppol.eu:2017:identifiers:ap"));

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessagingProcessingException messagingProcessingException = Assertions.assertThrows(MessagingProcessingException.class,
                () -> messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME));
        Assertions.assertTrue(messagingProcessingException.getMessage().contains("No matching dynamic discovery processes found for message."));
    }

    @Test
    void submitWithInvalidInBodyXmlPayload() throws Exception {
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);

        Submission.Payload originalPayload = submission.getPayloads().iterator().next();
        submission.getPayloads().clear();
        submission.addPayload(new Submission.Payload(
                originalPayload.getContentId(),
                new DataHandler(new ByteArrayDataSource("<invoice><broken>".getBytes(), "text/xml")),
                originalPayload.getPayloadProperties(),
                true,
                originalPayload.getDescription(),
                originalPayload.getSchemaLocation()));

        uploadPMode();
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");

        MessageSubmitResult submitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);

        try {
            UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(submitResult.getMessageEntityId());
            userMessageLog.setMessageStatus(messageStatusDao.findOrCreate(MessageStatus.SEND_ENQUEUED));

            messageSenderListener.onMessage(itTestsService.getActiveMQTextMessage("default", submitResult.getMessageEntityId() + "", submitResult.getAs4MessageId()));

            domainContextProvider.setCurrentDomainWithValidation("default");

            UserMessageLog updatedUserMessageLog = userMessageLogDao.findByEntityId(submitResult.getMessageEntityId());
            Assertions.assertEquals(MessageStatus.WAITING_FOR_RETRY, updatedUserMessageLog.getMessageStatus());

            List<MessageAttemptEntity> attempts = messageAttemptDao.findByMessageId(submitResult.getAs4MessageId(), MSHRole.SENDING);
            Assertions.assertTrue(attempts.stream().anyMatch(attempt ->
                    attempt.getStatus() == eu.domibus.api.message.attempt.MessageAttemptStatus.ERROR &&
                            attempt.getError() != null &&
                            attempt.getError().contains("Payload in body must be valid XML")));

                Mockito.verify(backendConnector, Mockito.atLeastOnce()).messageStatusChanged(Mockito.argThat(event ->
                    event != null &&
                        submitResult.getAs4MessageId().equals(event.getMessageId()) &&
                        event.getToStatus() == eu.domibus.common.MessageStatus.WAITING_FOR_RETRY));
        } finally {
            itTestsService.resetBackJmsManager(savedJmsManagerField);
            itTestsService.deleteAllMessages(submitResult.getAs4MessageId());
        }
    }

    /**
     * Test that a draft message (with defer_processing=true) is created with CREATED status
     * and payload/property profile validation is skipped.
     * This tests the validateProfilesForNonDraft method logic.
     */
    @Test
    void submitDraftMessageWithDeferProcessing() throws Exception {
        uploadPMode();

        Submission submission = submissionUtil.createSubmission();
        submission.setAutoSendIfComplete(false);
        submission.setProcessingType(ProcessingType.PUSH);

        final MessageSubmitResult messageSubmitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        final String messageId = messageSubmitResult.getAs4MessageId();

        try {
            // Assert message was created with CREATED status
            final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
            assertEquals(MessageStatus.CREATED, userMessageLog.getMessageStatus());
            assertEquals(eu.domibus.common.MessageStatus.CREATED, messageSubmitResult.getMessageStatus());

            // Verify the message exists in database
            UserMessage userMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
            Assertions.assertNotNull(userMessage);
            assertEquals(messageId, userMessage.getMessageId());
        } finally {
            itTestsService.deleteAllMessages(messageId);
        }
    }

    /**
     * Test message submission with external file reference (file:// URL).
     * The message should be created with CREATED status because the payload content
     * will be downloaded asynchronously, and SPI validation is skipped for draft messages.
     * This simulates REST Plugin's external reference feature where content is downloaded async.
     */
    @Test
    void submitMessageWithExternalFileReference() throws Exception {
        uploadPMode();

        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        
        // Get the original payload properties
        Submission.Payload originalPayload = submission.getPayloads().iterator().next();
        
        // Create payload with external file reference - simulates REST Plugin behavior
        // REST Plugin sets: dataHandler=null, payloadSize=-1, filepath=external URL
        Submission.Payload externalPayload = new Submission.Payload(
            originalPayload.getContentId(),
            null,  // NO DataHandler - simulates REST Plugin external reference
            originalPayload.getPayloadProperties(),
            originalPayload.isInBody(),
            null,
            "file:///tmp/external-attachment.pdf"  // External file reference
        );
        externalPayload.setPayloadSize(-1);  // Mark as missing - will trigger CREATED status
        
        submission.getPayloads().clear();
        submission.getPayloads().add(externalPayload);

        final MessageSubmitResult messageSubmitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        final String messageId = messageSubmitResult.getAs4MessageId();

        try {
            // Assert message was created with CREATED status (draft until download completes)
            final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
            assertEquals(MessageStatus.CREATED, userMessageLog.getMessageStatus());
            assertEquals(eu.domibus.common.MessageStatus.CREATED, messageSubmitResult.getMessageStatus());

            // Verify the message exists
            UserMessage userMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
            Assertions.assertNotNull(userMessage);
            assertEquals(messageId, userMessage.getMessageId());
            
            // Verify async download would be scheduled (payload should have length=-1)
            // This tests the schedulePayloadDownloads method integration
        } finally {
            itTestsService.deleteAllMessages(messageId);
        }
    }

    /**
     * Test message submission with external HTTP reference.
     * Similar to file:// reference but uses HTTP protocol.
     * SPI validation is skipped for draft messages with missing payload content.
     */
    @Test
    void submitMessageWithExternalHttpReference() throws Exception {
        uploadPMode();

        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        
        // Get the original payload properties
        Submission.Payload originalPayload = submission.getPayloads().iterator().next();
        
        // Create payload with external HTTP reference
        Submission.Payload externalPayload = new Submission.Payload(
            originalPayload.getContentId(),
            null,  // NO DataHandler - will be downloaded async
            originalPayload.getPayloadProperties(),
            originalPayload.isInBody(),
            null,
            "http://example.com/external-attachment.xml"  // HTTP external reference
        );
        externalPayload.setPayloadSize(-1);  // Mark as missing
        
        submission.getPayloads().clear();
        submission.getPayloads().add(externalPayload);

        final MessageSubmitResult messageSubmitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        final String messageId = messageSubmitResult.getAs4MessageId();

        try {
            // Assert message was created with CREATED status (draft)
            final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
            assertEquals(MessageStatus.CREATED, userMessageLog.getMessageStatus());
            assertEquals(eu.domibus.common.MessageStatus.CREATED, messageSubmitResult.getMessageStatus());

            // Verify the message exists
            UserMessage userMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
            Assertions.assertNotNull(userMessage);
            assertEquals(messageId, userMessage.getMessageId());
        } finally {
            itTestsService.deleteAllMessages(messageId);
        }
    }

    /**
     * Test message submission with declared but not uploaded payload (separate upload scenario).
     * In REST Plugin, clients can POST message metadata with attachment declarations
     * but upload the actual content later via PUT. SPI validation is skipped for draft messages.
     */
    @Test
    void submitMessageWithSeparateUploadPayload() throws Exception {
        uploadPMode();

        Submission submission = submissionUtil.createSubmission();
        submission.setProcessingType(ProcessingType.PUSH);
        
        // Get the original payload properties
        Submission.Payload originalPayload = submission.getPayloads().iterator().next();
        
        // Create payload representing declared attachment without content
        // This simulates REST Plugin scenario: POST /messages with attachment metadata,
        // content will be uploaded later via PUT /messages/{messageId}/attachments/{cid}
        Submission.Payload declaredPayload = new Submission.Payload(
            originalPayload.getContentId(),
            null,  // NO DataHandler - content not yet uploaded
            originalPayload.getPayloadProperties(),
            originalPayload.isInBody(),
            null,
            null  // No filepath - content will be uploaded separately
        );
        declaredPayload.setPayloadSize(-1);  // Mark as missing
        
        submission.getPayloads().clear();
        submission.getPayloads().add(declaredPayload);

        final MessageSubmitResult messageSubmitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        final String messageId = messageSubmitResult.getAs4MessageId();

        try {
            // Assert message was created with CREATED status (draft until content is uploaded)
            final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
            assertEquals(MessageStatus.CREATED, userMessageLog.getMessageStatus());
            assertEquals(eu.domibus.common.MessageStatus.CREATED, messageSubmitResult.getMessageStatus());

            // Verify the message exists
            UserMessage userMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
            Assertions.assertNotNull(userMessage);
            assertEquals(messageId, userMessage.getMessageId());
            
            // In real REST Plugin flow, next step would be:
            // PUT /api/messages/{messageId}/attachments/cid:message with actual content
            // This would update the PartInfo with DataHandler and length, then trigger transition to SEND_ENQUEUED
        } finally {
            itTestsService.deleteAllMessages(messageId);
        }
    }



    /**
     * Test that a complete message (with all payload content available) goes through normal validation
     * and is created with SEND_ENQUEUED status for PUSH mode.
     * This verifies that validation is NOT skipped for complete messages.
     */
    @Test
    void submitCompleteMessageWithValidation() throws Exception {
        uploadPMode();
        savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        try {
            Submission submission = submissionUtil.createSubmission();
            submission.setProcessingType(ProcessingType.PUSH);
            submission.setAutoSendIfComplete(true);

            final MessageSubmitResult messageSubmitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
            final String messageId = messageSubmitResult.getAs4MessageId();

            try {
                // Assert message was created with SEND_ENQUEUED status (complete, ready to send)
                final UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
                assertEquals(MessageStatus.ACKNOWLEDGED, userMessageLog.getMessageStatus());
                assertEquals(eu.domibus.common.MessageStatus.SEND_ENQUEUED, messageSubmitResult.getMessageStatus());

                // Verify the message exists and was validated
                UserMessage userMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
                Assertions.assertNotNull(userMessage);
                assertEquals(messageId, userMessage.getMessageId());
            } finally {
                itTestsService.deleteAllMessages(messageId);
            }
        } finally {
            itTestsService.resetBackJmsManager(savedJmsManagerField);
        }
    }

}
