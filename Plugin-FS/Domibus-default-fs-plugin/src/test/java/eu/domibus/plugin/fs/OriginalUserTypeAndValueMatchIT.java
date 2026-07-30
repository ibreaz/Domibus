package eu.domibus.plugin.fs;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.security.BasicAuthentication;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.message.MessageLogInfoFilter;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.test.PModeUtil;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;

import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.LOCATION;
import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.SEND_DELAY;
import static eu.domibus.plugin.fs.property.FSPluginPropertiesMetadataManagerImpl.SENT_ACTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the FS plugin propagates the originalSender/finalRecipient property type attribute
 * and that strict originalUser matching (type:value) works end-to-end.
 */
class OriginalUserTypeAndValueMatchIT extends AbstractFSPluginTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(OriginalUserTypeAndValueMatchIT.class);

    private static final String ORIGINAL_USER_PROPERTY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    private static final String STRICT_ORIGINAL_USER_MATCH_PROPERTY = "domibus.auth.originalUser.matchTypeAndValue.enabled";
    private static final String ORIGINAL_SENDER_VALUE = "C1";
    private static final String FINAL_RECIPIENT_VALUE = "C4";
    private static final String TYPED_ORIGINAL_USER = ORIGINAL_USER_PROPERTY_TYPE + ":" + ORIGINAL_SENDER_VALUE;
    private static final String TYPED_FINAL_RECIPIENT_USER = ORIGINAL_USER_PROPERTY_TYPE + ":" + FINAL_RECIPIENT_VALUE;

    @Autowired
    FSPluginImpl fsPlugin;

    @Autowired
    eu.domibus.plugin.fs.worker.FSSendMessagesService fsSendMessagesService;

    @Autowired
    eu.domibus.plugin.fs.queue.FSSendMessageListener fsSendMessageListener;

    @Autowired
    eu.domibus.ext.delegate.services.jms.JMSExtServiceDelegate jmsExtServiceDelegate;

    @Autowired
    private UserMessageService userMessageService;

    @Autowired
    private UserMessageSecurityService userMessageSecurityService;

    @Autowired
    PModeUtil pModeUtil;

    private File domainDefaultFSPluginLocation;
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

        eu.domibus.api.multitenancy.Domain currentDomain = domainContextProvider.getCurrentDomain();
        domibusPropertyProvider.setProperty(currentDomain, LOCATION, domainDefaultFSPluginLocation.getAbsolutePath());

        originalStrictMatchValue = Objects.requireNonNullElse(
                domibusPropertyProvider.getProperty(STRICT_ORIGINAL_USER_MATCH_PROPERTY), "");
        setStrictOriginalUserMatchProperty("true");
    }

    @AfterEach
    public void cleanUp() {
        setStrictOriginalUserMatchProperty(originalStrictMatchValue);
        SecurityContextHolder.clearContext();
        deleteAllMessages();
        if (domainDefaultFSPluginLocation != null) {
            eu.domibus.api.multitenancy.Domain currentDomain = domainContextProvider.getCurrentDomain();
            domibusPropertyProvider.setProperty(currentDomain, LOCATION, "/tmp/fs_plugin_data/default");
            domibusPropertyProvider.setProperty(currentDomain, SENT_ACTION, "delete");
            domibusPropertyProvider.setLongProperty(currentDomain, SEND_DELAY, 2000L);
        }
    }

    @Test
    void submitMessageWithTypedOriginalSender_roleUserMatchesWithTypeAndValue() throws Exception {
        UserMessage submittedMessage = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        assertTrue(hasPropertyWithType(submittedMessage, MessageConstants.ORIGINAL_SENDER, ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "originalSender property should be stored with separate type and value");

        authenticatePluginUser(TYPED_ORIGINAL_USER);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with originalUser [{}] was authorized for message [{}]", TYPED_ORIGINAL_USER, submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithTypedOriginalSender_valueOnlyRoleUserIsDenied() throws Exception {
        UserMessage submittedMessage = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage),
                "Plugin user with value-only originalUser should be denied when strict matching is enabled");

        LOG.debug("Plugin user with value-only originalUser was correctly denied: {}", exception.getMessage());
    }

    @Test
    void submitMessageWithTypedOriginalSender_legacyModeValueOnlyIsAuthorized() throws Exception {
        setStrictOriginalUserMatchProperty("false");
        UserMessage submittedMessage = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized in legacy mode for message [{}]", submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithTypedOriginalSender_adminUserIsAuthorizedWithoutOriginalUser() throws Exception {
        UserMessage submittedMessage = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        authenticateAdminUser();

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Admin user without originalUser was authorized for message [{}]", submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithTypedFinalRecipient_roleUserMatchesWithTypeAndValue() throws Exception {
        UserMessage submittedMessage = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        assertTrue(hasPropertyWithType(submittedMessage, MessageConstants.FINAL_RECIPIENT, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "finalRecipient property should be stored with separate type and value");

        authenticatePluginUser(TYPED_FINAL_RECIPIENT_USER);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with originalUser [{}] was authorized for message [{}]", TYPED_FINAL_RECIPIENT_USER, submittedMessage.getMessageId());
    }

    @Test
    void submitMessageWithTypedOriginalSender_typeMismatchWithSameValueIsDenied() throws Exception {
        String mismatchedTypedUser = "urn:oasis:names:tc:ebcore:partyid-type:iso6523:0088:C1";
        UserMessage submittedMessage = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        authenticatePluginUser(mismatchedTypedUser);

        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage),
                "Plugin user with mismatched type but same value should be denied when strict matching is enabled");

        LOG.debug("Plugin user with mismatched type was correctly denied: {}", exception.getMessage());
    }

    @Test
    void submitMessageWithBlankOriginalSenderType_valueOnlyIsAuthorizedInStrictMode() throws Exception {
        UserMessage submittedMessage = submitMessage(ORIGINAL_SENDER_VALUE, null, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        assertTrue(hasPropertyWithType(submittedMessage, MessageConstants.ORIGINAL_SENDER, ORIGINAL_SENDER_VALUE, null),
                "originalSender property should be stored without type");

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(submittedMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized for blank-typed originalSender in strict mode for message [{}]", submittedMessage.getMessageId());
    }

    private UserMessage submitMessage(String originalSender, String originalSenderType, String finalRecipient, String finalRecipientType) throws Exception {
        assertEquals(1, userMessageDao.findAll().size());

        final File outFolder = new File(domainDefaultFSPluginLocation, "OUT");
        FileUtils.forceMkdir(outFolder);

        final String metadataContent = buildMetadataXml(originalSender, originalSenderType, finalRecipient, finalRecipientType);
        FileUtils.writeStringToFile(new File(outFolder, "metadata.xml"), metadataContent, StandardCharsets.UTF_8);

        final String fileToBeSubmitted = "file1.txt";
        final File file = new File(outFolder, fileToBeSubmitted);
        file.setLastModified(DateUtils.addMinutes(new Date(), -10).getTime());
        FileUtils.writeByteArrayToFile(file, "hello".getBytes(StandardCharsets.UTF_8));

        eu.domibus.api.multitenancy.Domain currentDomain = domainContextProvider.getCurrentDomain();
        domibusPropertyProvider.setLongProperty(currentDomain, SEND_DELAY, 0L);

        Object savedJmsManager = null;
        try {
            savedJmsManager = modifyJmsManagerToSubmitUserMessage(currentDomain);
            fsSendMessagesService.sendMessages(() -> false);
        } finally {
            itTestsService.setJmsManager(savedJmsManager);
        }

        domainContextProvider.setCurrentDomain(currentDomain);

        final List<UserMessage> allMessages = userMessageDao.findAll();
        assertEquals(2, allMessages.size());

        return allMessages.stream().max(Comparator.comparing(eu.domibus.api.model.AbstractBaseAuditEntity::getCreationTime)).get();
    }

    private String buildMetadataXml(String originalSender, String originalSenderType, String finalRecipient, String finalRecipientType) {
        String originalSenderTypeAttr = originalSenderType != null ? " type=\"" + originalSenderType + "\"" : "";
        String finalRecipientTypeAttr = finalRecipientType != null ? " type=\"" + finalRecipientType + "\"" : "";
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
                "        <Property name=\"originalSender\"" + originalSenderTypeAttr + ">" + originalSender + "</Property>\n" +
                "        <Property name=\"finalRecipient\"" + finalRecipientTypeAttr + ">" + finalRecipient + "</Property>\n" +
                "    </MessageProperties>\n" +
                "    <ProcessingType>PUSH</ProcessingType>\n" +
                "</UserMessage>";
    }

    private Object modifyJmsManagerToSubmitUserMessage(eu.domibus.api.multitenancy.Domain domain) {
        Object savedJmsManager = org.springframework.test.util.ReflectionTestUtils.getField(jmsExtServiceDelegate, "jmsManager");

        org.springframework.test.util.ReflectionTestUtils.setField(jmsExtServiceDelegate, "jmsManager", new eu.domibus.core.jms.JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(eu.domibus.api.jms.JmsMessage message, jakarta.jms.Queue destination) {
                LOG.info("Jms override [{}] [{}]", message, destination);
                String fileName = message.getStringProperty(MessageConstants.FILE_NAME);
                fsSendMessageListener.processFile(fileName, domain.getCode());
            }
        });
        return savedJmsManager;
    }

    private boolean hasPropertyWithType(UserMessage userMessage, String propertyName, String expectedValue, String expectedType) {
        if (userMessage.getMessageProperties() == null) {
            return false;
        }
        return userMessage.getMessageProperties().stream()
                .anyMatch(property -> propertyName.equals(property.getName())
                        && expectedValue.equals(property.getValue())
                        && (expectedType == null ? property.getType() == null : expectedType.equals(property.getType())));
    }

    private void authenticatePluginUser(String originalUser) {
        BasicAuthentication authentication = new BasicAuthentication("pluginUser1", "pwd");
        authentication.setAuthenticated(true);
        authentication.setAuthorityList(Collections.singleton(new SimpleGrantedAuthority(AuthRole.ROLE_USER.name())));
        authentication.setOriginalUser(originalUser);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private void authenticateAdminUser() {
        BasicAuthentication authentication = new BasicAuthentication("adminUser1", "pwd");
        authentication.setAuthenticated(true);
        authentication.setAuthorityList(Collections.singleton(new SimpleGrantedAuthority(AuthRole.ROLE_ADMIN.name())));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private void setStrictOriginalUserMatchProperty(String value) {
        setGlobalProperty(STRICT_ORIGINAL_USER_MATCH_PROPERTY, value);
    }
}
