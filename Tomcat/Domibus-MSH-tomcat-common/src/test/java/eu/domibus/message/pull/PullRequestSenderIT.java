package eu.domibus.message.pull;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.SoapService;
import eu.domibus.core.message.pull.PullContext;
import eu.domibus.core.message.pull.PullRequestSender;
import eu.domibus.core.pulling.PullRequest;
import eu.domibus.core.pulling.PullRequestDao;
import eu.domibus.core.status.DomibusStatusService;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.activemq.command.ActiveMQTextMessage;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.WebServiceException;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.mockito.ArgumentCaptor;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE;
import static org.apache.commons.lang3.tuple.Pair.of;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PullRequestSenderIT extends AbstractTomcatTestIT {

    private static final String PULL_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull";

    @Autowired
    private SoapService soapService;

    @Autowired
    private SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    private PullRequestSender sender;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @Autowired
    private MSHDispatcher mshDispatcher;

    @Autowired
    private PullRequestDao pullRequestDao;

    @Autowired
    private DomibusStatusService domibusStatusService;

    private final DomibusStatusService domibusStatusServiceMock = Mockito.mock(DomibusStatusService.class);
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
        uploadPMode();

        ReflectionTestUtils.setField(sender, "domibusStatusService", domibusStatusServiceMock);
    }

    @AfterEach
    public void tearDown() throws Exception {
        ReflectionTestUtils.setField(sender, "domibusStatusService", domibusStatusService);
        try {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_ski.enabled", originalSkiEnabled);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
        } finally {
            if (originalPMode == null) {
                deleteCurrentPMode();
            } else {
                pModeProvider.updatePModes(originalPMode, "restore PMode after PULL sender test");
            }
        }
    }

    @Test
    void sendPullRequest_noUserMessage() throws Exception {
        String uuid = UUID.randomUUID().toString();
        pullRequestDao.savePullRequest(getPullRequest("mpc", uuid));
        ActiveMQTextMessage map = getPullRequestMessageMap(uuid);

        final SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage("validAS4Response.xml", "123");
        Mockito.when(mshDispatcher.dispatch(any(SOAPMessage.class), anyString(), Mockito.any(Boolean.class), any(SecurityProfileConfiguration.class), any(LegConfiguration.class), anyString())).thenReturn(soapMessage);

        sender.processOutgoingPullRequest(map);

        Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest());
    }

    @Test
    void sendPullRequest_ok() throws Exception {

        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);

        String uuid = UUID.randomUUID().toString();
        pullRequestDao.savePullRequest(getPullRequest("mpc", uuid));
        ActiveMQTextMessage map = getPullRequestMessageMap(uuid);

        String messageId = UUID.randomUUID().toString();
        final SOAPMessage soapMessageOk = soapSampleUtil.createSOAPMessage("PullrequestResponse_1_message.xml", messageId);
        Mockito.when(mshDispatcher.dispatch(any(SOAPMessage.class), anyString(), Mockito.any(Boolean.class), any(SecurityProfileConfiguration.class), any(LegConfiguration.class), anyString())).thenReturn(soapMessageOk);

        sender.processOutgoingPullRequest(map);

        Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest());

        Assertions.assertEquals(MessageStatus.RECEIVED, userMessageLogDao.getMessageStatus(messageId, MSHRole.RECEIVING));
        itTestsService.deleteAllMessages(messageId);
    }

    @Test
    void sendPullRequest_whenSecurityProfileDefinedOnPartyOverridingLeg() throws Exception {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);

        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("profile=\"rsa\"", "profile=\"rsa_ski\"");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa\"");
        toReplace.put("endpoint=\"http://localhost:8080/domibus/services/msh\"",
                "endpoint=\"http://localhost:8080/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);

        String messageId = UUID.randomUUID().toString();
        try {
            enableSecurityProfiles();

            String uuid = UUID.randomUUID().toString();
            pullRequestDao.savePullRequest(getPullRequest(PULL_MPC, uuid));
            ActiveMQTextMessage map = getOutgoingPullRequestMessage(uuid);

            final SOAPMessage soapMessageOk = createPullResponseWithSecurityProfileMetadata(messageId);
            ArgumentCaptor<SecurityProfileConfiguration> securityProfileCaptor = ArgumentCaptor.forClass(SecurityProfileConfiguration.class);
            Mockito.when(mshDispatcher.dispatch(any(SOAPMessage.class), anyString(), Mockito.any(Boolean.class), securityProfileCaptor.capture(), any(LegConfiguration.class), anyString()))
                    .thenReturn(soapMessageOk);

            sender.processOutgoingPullRequest(map);

            Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest());
            Assertions.assertEquals("rsa_bst", securityProfileCaptor.getValue().getSecurityProfile().getCode());
            Assertions.assertEquals(MessageStatus.RECEIVED, userMessageLogDao.getMessageStatus(messageId, MSHRole.RECEIVING));
        } finally {
            itTestsService.deleteAllMessages(messageId);
            disableSecurityProfiles();
        }
    }

    @Test
    void sendPullRequest_whenResponseUsesInitiatorProfileDifferentFromRequest() throws Exception {
        uploadPullPModeWithDifferentPartyProfiles();
        enableSecurityProfiles();
        when(backendConnectorProvider.getBackendConnector(anyString())).thenReturn(backendConnectorMock);

        String uuid = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try {
            pullRequestDao.savePullRequest(getPullRequest(PULL_MPC, uuid));
            SOAPMessage response = createPullResponseWithSecurityProfileMetadata(messageId);
            ArgumentCaptor<SecurityProfileConfiguration> requestProfile = ArgumentCaptor.forClass(SecurityProfileConfiguration.class);
            when(mshDispatcher.dispatch(any(SOAPMessage.class), anyString(), any(Boolean.class), requestProfile.capture(), any(LegConfiguration.class), anyString()))
                    .thenReturn(response);

            sender.processOutgoingPullRequest(getOutgoingPullRequestMessage(uuid));

            Assertions.assertEquals("rsa_bst", requestProfile.getValue().getSecurityProfile().getCode());
            Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest());
            Assertions.assertEquals(MessageStatus.RECEIVED, userMessageLogDao.getMessageStatus(messageId, MSHRole.RECEIVING),
                    "The RSA response addressed to red_gw must not be validated using the BST request profile of blue_gw");
            Assertions.assertEquals("rsa", userMessageLogDao.findByMessageId(messageId, MSHRole.RECEIVING).getSecurityProfile());
        } finally {
            pullRequestDao.deletePullRequest(uuid);
            itTestsService.deleteAllMessages(messageId);
        }
    }

    @Test
    void sendPullRequest_whenProfilesInactiveAndPartyOverrideRemains() throws Exception {
        uploadPullPModeWithDifferentPartyProfiles();
        disableSecurityProfiles();
        when(backendConnectorProvider.getBackendConnector(anyString())).thenReturn(backendConnectorMock);

        String uuid = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try {
            pullRequestDao.savePullRequest(getPullRequest(PULL_MPC, uuid));
            SOAPMessage response = createPullResponseWithSecurityProfileMetadata(messageId);
            when(mshDispatcher.dispatch(any(SOAPMessage.class), anyString(), any(Boolean.class), any(SecurityProfileConfiguration.class), any(LegConfiguration.class), anyString()))
                    .thenReturn(response);
            Mockito.clearInvocations(mshDispatcher);

            sender.processOutgoingPullRequest(getOutgoingPullRequestMessage(uuid));

            ArgumentCaptor<SecurityProfileConfiguration> requestProfile = ArgumentCaptor.forClass(SecurityProfileConfiguration.class);
            verify(mshDispatcher).dispatch(any(SOAPMessage.class), anyString(), any(Boolean.class), requestProfile.capture(), any(LegConfiguration.class), anyString());
            Assertions.assertTrue(requestProfile.getValue().isLegacyConfiguration());
            Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest());
            Assertions.assertEquals(MessageStatus.RECEIVED, userMessageLogDao.getMessageStatus(messageId, MSHRole.RECEIVING));
            Assertions.assertNull(userMessageLogDao.findByMessageId(messageId, MSHRole.RECEIVING).getSecurityProfile());
        } finally {
            pullRequestDao.deletePullRequest(uuid);
            itTestsService.deleteAllMessages(messageId);
        }
    }

    private void uploadPullPModeWithDifferentPartyProfiles() throws Exception {
        Map<String, String> toReplace = new HashMap<>();
        toReplace.put("party=\"blue_gw\"", "party=\"red_gw\"");
        toReplace.put("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"rsa\"");
        toReplace.put("endpoint=\"http://localhost:8080/domibus/services/msh\"",
                "endpoint=\"http://localhost:8080/domibus/services/msh\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModeTemplate.xml", toReplace);
    }

    @Test
    void sendPullRequestReceivesUserMessageWithPartyOverrideAndEquivalentCandidateLegs() throws Exception {
        Map<String, String> replacements = new HashMap<>();
        replacements.put("party=\"blue_gw\"", "party=\"red_gw\"");
        replacements.put("(<process name=\"pullProcess\"[\\s\\S]*?<initiatorParty name=\")blue_gw\"", "$1red_gw\"");
        replacements.put("(<process name=\"pullProcess\"[\\s\\S]*?<responderParty name=\")red_gw\"", "$1blue_gw\"");
        replacements.put("<party name=\"red_gw\"", "<party name=\"red_gw\" securityProfile=\"rsa\"");
        replacements.put("<party name=\"blue_gw\"", "<party name=\"blue_gw\" securityProfile=\"rsa_bst\"");
        uploadPMode(null, "dataset/pmode/PModePullSecurityProfilesMultiLeg.xml", replacements);
        enableSecurityProfiles();
        when(backendConnectorProvider.getBackendConnector(anyString())).thenReturn(backendConnectorMock);

        String uuid = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try {
            pullRequestDao.savePullRequest(getPullRequest(PULL_MPC, uuid));
            SOAPMessage response = createPullResponseWithSecurityProfileMetadata(messageId);
            ArgumentCaptor<SecurityProfileConfiguration> requestProfile = ArgumentCaptor.forClass(SecurityProfileConfiguration.class);
            when(mshDispatcher.dispatch(any(SOAPMessage.class), anyString(), any(Boolean.class), requestProfile.capture(), any(LegConfiguration.class), anyString()))
                    .thenReturn(response);

            sender.processOutgoingPullRequest(getOutgoingPullRequestMessage(uuid));

            Assertions.assertEquals("rsa_bst", requestProfile.getValue().getSecurityProfile().getCode());
            Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest());
            Assertions.assertEquals(MessageStatus.RECEIVED, userMessageLogDao.getMessageStatus(messageId, MSHRole.RECEIVING));
            Assertions.assertEquals("rsa", userMessageLogDao.findByMessageId(messageId, MSHRole.RECEIVING).getSecurityProfile());
        } finally {
            pullRequestDao.deletePullRequest(uuid);
            itTestsService.deleteAllMessages(messageId);
        }
    }

    @ParameterizedTest(name = "ambiguousLegs={0}")
    @ValueSource(booleans = {false, true})
    void sendPullRequestNotifiesBackendWhenReceivingProfileSelectionFails(boolean ambiguousLegs) throws Exception {
        // Keep the successful multi-leg PULL fixture; vary only the receiving rejection reason.
        Map<String, String> replacements = new HashMap<>();
        replacements.put("party=\"blue_gw\"", "party=\"red_gw\"");
        replacements.put("(<process name=\"pullProcess\"[\\s\\S]*?<initiatorParty name=\")blue_gw\"", "$1red_gw\"");
        replacements.put("(<process name=\"pullProcess\"[\\s\\S]*?<responderParty name=\")red_gw\"", "$1blue_gw\"");
        replacements.put("<party name=\"red_gw\"", "<party name=\"red_gw\" securityProfile=\"" + (ambiguousLegs ? "rsa" : "rsa_ski") + "\"");
        replacements.put("<party name=\"blue_gw\"", "<party name=\"blue_gw\" securityProfile=\"rsa_bst\"");
        if (ambiguousLegs) {
            replacements.put("<legConfiguration name=\"pullTestcase1tc1ActionBST\"",
                    "<legConfiguration name=\"pullTestcase1tc1ActionBST\" payloadProfile=\"MessageProfile\"");
        }
        uploadPMode(null, "dataset/pmode/PModePullSecurityProfilesMultiLeg.xml", replacements);
        enableSecurityProfiles();
        when(backendConnectorProvider.getBackendConnector(anyString())).thenReturn(backendConnectorMock);
        backendConnectorMock.clear();

        String uuid = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try {
            pullRequestDao.savePullRequest(getPullRequest(PULL_MPC, uuid));
            SOAPMessage response = createPullResponseWithSecurityProfileMetadata(messageId);
            when(mshDispatcher.dispatch(any(SOAPMessage.class), anyString(), any(Boolean.class), any(SecurityProfileConfiguration.class), any(LegConfiguration.class), anyString()))
                    .thenReturn(response);
            ActiveMQTextMessage request = getOutgoingPullRequestMessage(uuid);
            request.setStringProperty(PullContext.NOTIFY_BUSINNES_ON_ERROR, "true");

            Assertions.assertAll(
                    () -> {
                        WebServiceException failure = Assertions.assertThrows(WebServiceException.class,
                                () -> sender.processOutgoingPullRequest(request));
                        EbMS3Exception ebmsFailure = ExceptionUtils.throwableOfType(failure, EbMS3Exception.class);
                        Assertions.assertNotNull(ebmsFailure);
                        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, ebmsFailure.getEbMS3ErrorCode());
                        Assertions.assertEquals(messageId, ebmsFailure.getRefToMessageId());
                    },
                    () -> {
                        var notification = backendConnectorMock.getMessageReceiveFailureEvent();
                        Assertions.assertNotNull(notification, "A receiving PMode rejection must notify the requesting backend");
                        Assertions.assertEquals(messageId, notification.getMessageId());
                        var error = notification.getErrorResult();
                        Assertions.assertEquals(messageId, error.getMessageInErrorId());
                        Assertions.assertEquals(eu.domibus.common.MSHRole.RECEIVING, error.getMshRole());
                        Assertions.assertEquals("EBMS:0001", error.getErrorCodeAsString());
                        Assertions.assertTrue(error.getErrorDetail().contains(ambiguousLegs
                                ? "Ambiguous receiving leg configurations" : "does not match the message security profile"), error.getErrorDetail());
                    },
                    () -> Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest()),
                    () -> Assertions.assertNull(userMessageLogDao.findByMessageId(messageId, MSHRole.RECEIVING)));
        } finally {
            pullRequestDao.deletePullRequest(uuid);
            itTestsService.deleteAllMessages(messageId);
            backendConnectorMock.clear();
        }
    }

    private SOAPMessage createPullResponseWithSecurityProfileMetadata(String messageId) throws Exception {
        SOAPMessage response = soapSampleUtil.createSOAPMessage("PullrequestResponse_1_message.xml", messageId);
        var metadata = soapService.getMessageWithSecurityProfileMetadata(response.getSOAPPart().getEnvelope());
        response.setProperty(DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA, metadata);
        Assertions.assertEquals("rsa", securityProfileProvider.determineSecurityProfile(metadata.getSecurityProfileMetadata()).getCode());
        return response;
    }

    private ActiveMQTextMessage getOutgoingPullRequestMessage(String uuid) {
        // PullMessageServiceImpl reverses the UserMessage PMode key before enqueuing the request.
        return itTestsService.getActiveMQTextMessage(
                of(MessageConstants.DOMAIN, "default"),
                of(PullContext.MPC, PULL_MPC),
                of(PullContext.PMODE_KEY, soapSampleUtil.composePModeKey(
                        "red_gw", "blue_gw", "testService1", "tc1Action", "", "pullTestcase1tc1Action")),
                of(PullContext.PULL_REQUEST_ID, uuid));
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

    @Test
    public void sendPullRequest_whenDomibusIsNotReady() {
        String uuid = UUID.randomUUID().toString();
        pullRequestDao.savePullRequest(getPullRequest("mpc", uuid));
        ActiveMQTextMessage map = getPullRequestMessageMap(uuid);

        when(domibusStatusServiceMock.isNotReady()).thenReturn(true);

        sender.processOutgoingPullRequest(map);

        Assertions.assertEquals(0, pullRequestDao.countPendingPullRequest());
    }

    private ActiveMQTextMessage getPullRequestMessageMap(String uuid) {
        return itTestsService.getActiveMQTextMessage(
                of(MessageConstants.DOMAIN, "default"),
                of(PullContext.MPC, "mpc"),
                of(PullContext.PMODE_KEY, soapSampleUtil.composePModeKey(
                        "blue_gw", "red_gw",
                        "testService1", "tc1Action",
                        "", "pushTestcase1tc1Action")),
                of(PullContext.PULL_REQUEST_ID, uuid)
        );
    }

    private static PullRequest getPullRequest(String mpc, String uuid) {
        PullRequest pullRequest = new PullRequest();
        pullRequest.setUuid(uuid);
        pullRequest.setMpc(mpc);
        pullRequest.setCreationTime(new Date());
        pullRequest.setNodeId(-1);
        return pullRequest;
    }
}
