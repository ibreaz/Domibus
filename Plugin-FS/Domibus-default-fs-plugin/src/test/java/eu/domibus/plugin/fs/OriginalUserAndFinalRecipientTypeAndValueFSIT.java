package eu.domibus.plugin.fs;

import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.model.AbstractBaseAuditEntity;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.security.BasicAuthentication;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.ext.delegate.services.jms.JMSExtServiceDelegate;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.plugin.fs.queue.FSSendMessageListener;
import eu.domibus.plugin.fs.worker.FSSendMessagesService;
import eu.domibus.test.PModeUtil;
import jakarta.jms.Queue;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;

import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.LOCATION;
import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.SEND_DELAY;
import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.SENT_ACTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OriginalUserAndFinalRecipientTypeAndValueFSIT extends AbstractFSPluginTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(OriginalUserAndFinalRecipientTypeAndValueFSIT.class);
    private static final String ORIGINAL_USER_PROPERTY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    private static final String STRICT_ORIGINAL_USER_MATCH_PROPERTY = "domibus.auth.originalUser.matchTypeAndValue.enabled";
    private static final String ORIGINAL_SENDER_VALUE = "C1";
    private static final String FINAL_RECIPIENT_VALUE = "C4";
    private static final String TYPED_ORIGINAL_SENDER = ORIGINAL_USER_PROPERTY_TYPE + ":C1";
    private static final String TYPED_FINAL_RECIPIENT_USER = ORIGINAL_USER_PROPERTY_TYPE + ":C4";
    private static final String MISMATCHED_TYPED_USER = "urn:oasis:names:tc:ebcore:partyid-type:iso6523:0088:C1";

    @Autowired
    FSPluginImpl fsPlugin;

    @Autowired
    FSSendMessagesService fsSendMessagesService;

    @Autowired
    JMSExtServiceDelegate jmsExtServiceDelegate;

    @Autowired
    FSSendMessageListener fsSendMessageListener;

    @Autowired
    PModeUtil pModeUtil;

    @Autowired
    private UserMessageSecurityService userMessageSecurityService;

    @Autowired
    private eu.domibus.api.usermessage.UserMessageService userMessageService;

    File domainDefaultFSPluginLocation;
    private Domain currentDomain;
    private AuthenticationEntity pluginUser;
    private String originalStrictMatchValue;

    @BeforeEach
    @Override
    public void before() throws XmlProcessingException, IOException {
        super.before();
        pModeUtil.uploadPmode(null, "PModeTemplate_fs.xml");

        deleteAllMessages();

        domainDefaultFSPluginLocation = new File("target/fsPlugin/default");
        FileUtils.deleteDirectory(domainDefaultFSPluginLocation);
        FileUtils.forceMkdir(domainDefaultFSPluginLocation);

        currentDomain = domainContextProvider.getCurrentDomain();
        domibusPropertyProvider.setProperty(currentDomain, LOCATION, domainDefaultFSPluginLocation.getAbsolutePath());
        originalStrictMatchValue = java.util.Objects.requireNonNullElse(
            domibusPropertyProvider.getProperty(STRICT_ORIGINAL_USER_MATCH_PROPERTY), "");
        setStrictOriginalUserMatchProperty("true");
    }

    @AfterEach
    public void clean() {
        deleteAllMessages();
        setStrictOriginalUserMatchProperty(originalStrictMatchValue);
        domibusPropertyProvider.setProperty(currentDomain, LOCATION, "/tmp/fs_plugin_data/default");
        domibusPropertyProvider.setProperty(currentDomain, SENT_ACTION, "delete");
        domibusPropertyProvider.setLongProperty(currentDomain, SEND_DELAY, 2000L);
        SecurityContextHolder.clearContext();

        itTestsService.resetBackJmsManager(itTestsService.getOriginalJmsManager());

        if (pluginUser != null) {
            itTestsService.removePluginUser(pluginUser);
        }
    }

    @Test
    void submitMessageWithTypedOriginalSender_adminUserIsAuthorizedWithoutOriginalUser() throws IOException {
        UserMessage submittedMessage = submitTypedOriginalSenderMessage("adminUser");

        authenticateAdminUser();
        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Admin user without originalUser was authorized for message [{}]", submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithTypedOriginalSender_roleUserMatchesWithTypeAndValue() throws IOException {
        UserMessage submittedMessage = submitTypedOriginalSenderMessage("roleUser");

        authenticatePluginUser(TYPED_ORIGINAL_SENDER);
        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with typed originalUser [{}] was authorized for message [{}]", TYPED_ORIGINAL_SENDER, submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithTypedOriginalSender_valueOnlyRoleUserIsDenied() throws IOException {
        UserMessage submittedMessage = submitTypedOriginalSenderMessage("valueOnlyUser");

        authenticatePluginUser("C1");
        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage),
                "Plugin user with value-only originalUser should be denied when strict matching is enabled");

        LOG.debug("Plugin user with value-only originalUser was correctly denied: {}", exception.getMessage());
    }

    @Test
    void submitMessageWithTypedFinalRecipient_roleUserMatchesWithTypeAndValue() throws IOException {
        UserMessage submittedMessage = submitTypedOriginalSenderMessage("typedFinalRecipientUser");

        authenticatePluginUser(TYPED_FINAL_RECIPIENT_USER);
        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with typed finalRecipient [{}] was authorized for message [{}]", TYPED_FINAL_RECIPIENT_USER, submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithTypedOriginalSender_typeMismatchWithSameValueIsDenied() throws IOException {
        UserMessage submittedMessage = submitTypedOriginalSenderMessage("typeMismatchUser");

        authenticatePluginUser(MISMATCHED_TYPED_USER);
        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage),
                "Plugin user with mismatched type but same value should be denied when strict matching is enabled");

        LOG.debug("Plugin user with mismatched type was correctly denied: {}", exception.getMessage());
    }

    @Test
    void submitMessageWithTypedOriginalSender_legacyModeValueOnlyIsAuthorized() throws IOException {
        setStrictOriginalUserMatchProperty("false");
        UserMessage submittedMessage = submitTypedOriginalSenderMessage("legacyModeValueOnlyUser");

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);
        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized in legacy mode for message [{}]", submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithBlankOriginalSenderType_valueOnlyIsAuthorizedInStrictMode() throws IOException {
        UserMessage submittedMessage = submitTypedOriginalSenderMessage(
                "blankOriginalSenderTypeUser",
                ORIGINAL_SENDER_VALUE,
                null,
                FINAL_RECIPIENT_VALUE,
                ORIGINAL_USER_PROPERTY_TYPE);

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);
        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized for blank-typed originalSender in strict mode for message [{}]", submittedMessage.getMessageId());
    }

    private UserMessage submitTypedOriginalSenderMessage(String testName) throws IOException {
        return submitTypedOriginalSenderMessage(
                testName,
                ORIGINAL_SENDER_VALUE,
                ORIGINAL_USER_PROPERTY_TYPE,
                FINAL_RECIPIENT_VALUE,
                ORIGINAL_USER_PROPERTY_TYPE);
    }

    private UserMessage submitTypedOriginalSenderMessage(
            String testName,
            String originalSenderValue,
            String originalSenderType,
            String finalRecipientValue,
            String finalRecipientType) throws IOException {
        assertEquals(1, userMessageDao.findAll().size());

        pluginUser = itTestsService.createPluginUser(AuthRole.ROLE_ADMIN, "defaultUser", ".2yHNdJshvLevRGLMijsWM");

        File testRootFolder = new File("target/fsPlugin/" + testName);
        FileUtils.deleteDirectory(testRootFolder);
        FileUtils.forceMkdir(testRootFolder);
        domibusPropertyProvider.setProperty(currentDomain, LOCATION, testRootFolder.getAbsolutePath());

        final File outFolder = new File(testRootFolder, "OUT");
        FileUtils.forceMkdir(outFolder);

        FileUtils.writeStringToFile(
            new File(outFolder, "metadata.xml"),
            buildMetadataXml(originalSenderValue, originalSenderType, finalRecipientValue, finalRecipientType),
            StandardCharsets.UTF_8);

        final String fileName = "file1.txt";
        final File file = new File(outFolder, fileName);
        file.setLastModified(DateUtils.addMinutes(new java.util.Date(), -10).getTime());
        FileUtils.writeByteArrayToFile(file, "hello".getBytes(StandardCharsets.UTF_8));

        domibusPropertyProvider.setLongProperty(currentDomain, SEND_DELAY, 0L);

        Object savedExtJmsManager = null;
        Object savedCoreJmsManager = null;
        try {
            savedExtJmsManager = modifyJmsManagerToSubmitUserMessage();
            savedCoreJmsManager = itTestsService.modifyJmsManagerToSubmitUserMessage();
            fsSendMessagesService.sendMessages(() -> false);
        } finally {
            itTestsService.setJmsManager(savedCoreJmsManager);
            ReflectionTestUtils.setField(jmsExtServiceDelegate, "jmsManager", savedExtJmsManager);
        }

        domainContextProvider.setCurrentDomain(currentDomain);

        final List<UserMessage> allMessages = userMessageDao.findAll();
        assertEquals(2, allMessages.size());

        UserMessage latestMessage = allMessages.stream()
                .max(Comparator.comparing(AbstractBaseAuditEntity::getCreationTime))
                .orElseThrow();
        UserMessage submittedMessage = userMessageService.getMessageEntity(latestMessage.getMessageId(), MSHRole.SENDING);
        assertNotNull(submittedMessage);
        assertTrue(submittedMessage.getMessageProperties().stream()
                .anyMatch(property -> MessageConstants.ORIGINAL_SENDER.equals(property.getName())
                && originalSenderValue.equals(property.getValue())
                && java.util.Objects.equals(originalSenderType, property.getType())));

        return submittedMessage;
    }

    private Object modifyJmsManagerToSubmitUserMessage() {
        Object savedJmsManager = ReflectionTestUtils.getField(jmsExtServiceDelegate, "jmsManager");
        Domain domain = domainContextProvider.getCurrentDomain();

        ReflectionTestUtils.setField(jmsExtServiceDelegate, "jmsManager", new JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                String fileName = message.getStringProperty(MessageConstants.FILE_NAME);
                fsSendMessageListener.processFile(fileName, domain.getCode());
            }

            @Override
            public void sendMapMessageToQueue(JmsMessage message, Queue destination) {
                // ignore schedule/map messages used during message submission
            }
        });
        return savedJmsManager;
    }

    private String buildMetadataXml(String originalSenderValue, String originalSenderType, String finalRecipientValue, String finalRecipientType) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<UserMessage xmlns=\"http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/\">\n" +
                "    <PartyInfo>\n" +
                "        <From>\n" +
                "            <PartyId type=\"urn:oasis:names:tc:ebcore:partyid-type:unregistered\">domibus-blue</PartyId>\n" +
                "            <Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender</Role>\n" +
                "        </From>\n" +
                "        <To>\n" +
                "            <PartyId type=\"urn:oasis:names:tc:ebcore:partyid-type:unregistered\">domibus-red</PartyId>\n" +
                "            <Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver</Role>\n" +
                "        </To>\n" +
                "    </PartyInfo>\n" +
                "    <CollaborationInfo>\n" +
                "        <Service type=\"tc1\">bdx:noprocess</Service>\n" +
                "        <Action>TC1Leg1</Action>\n" +
                "    </CollaborationInfo>\n" +
                "    <MessageProperties>\n" +
                "        <Property name=\"originalSender\"" + propertyTypeAttribute(originalSenderType) + ">" + originalSenderValue + "</Property>\n" +
                "        <Property name=\"finalRecipient\"" + propertyTypeAttribute(finalRecipientType) + ">" + finalRecipientValue + "</Property>\n" +
                "    </MessageProperties>\n" +
                "    <ProcessingType>PUSH</ProcessingType>\n" +
                "</UserMessage>";
    }

    private String propertyTypeAttribute(String propertyType) {
        return propertyType == null ? "" : " type=\"" + propertyType + "\"";
    }

    private void authenticateAdminUser() {
        BasicAuthentication authentication = new BasicAuthentication("adminUser1", "pwd");
        authentication.setAuthenticated(true);
        authentication.setAuthorityList(java.util.Collections.singleton(new SimpleGrantedAuthority(AuthRole.ROLE_ADMIN.name())));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private void authenticatePluginUser(String originalUser) {
        BasicAuthentication authentication = new BasicAuthentication("pluginUser1", "pwd");
        authentication.setAuthenticated(true);
        authentication.setAuthorityList(java.util.Collections.singleton(new SimpleGrantedAuthority(AuthRole.ROLE_USER.name())));
        authentication.setOriginalUser(originalUser);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private void setStrictOriginalUserMatchProperty(String value) {
        setGlobalProperty(STRICT_ORIGINAL_USER_MATCH_PROPERTY, value);
    }
}
