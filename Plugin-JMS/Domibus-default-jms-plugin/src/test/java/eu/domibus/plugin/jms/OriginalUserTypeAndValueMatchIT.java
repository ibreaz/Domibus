package eu.domibus.plugin.jms;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.security.BasicAuthentication;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.message.MessageLogInfoFilter;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.plugin.Submission;
import eu.domibus.test.common.JMSMessageUtil;
import eu.domibus.test.common.SubmissionUtil;
import org.apache.activemq.command.ActiveMQMapMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import jakarta.jms.MapMessage;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static eu.domibus.plugin.jms.JMSMessageConstants.JMS_BACKEND_MESSAGE_TYPE_PROPERTY_KEY;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_ENTITY_ID;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_ID;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_TYPE_SEND_SUCCESS;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_TYPE_SUBMIT;
import static eu.domibus.plugin.jms.JMSMessageConstants.MESSAGE_TYPE_SUBMIT_RESPONSE;
import static eu.domibus.plugin.jms.JMSMessageConstants.PROPERTY_FINAL_RECIPIENT;
import static eu.domibus.plugin.jms.JMSMessageConstants.PROPERTY_FINAL_RECIPIENT_TYPE;
import static eu.domibus.plugin.jms.JMSMessageConstants.PROPERTY_ORIGINAL_SENDER;
import static eu.domibus.plugin.jms.JMSMessageConstants.PROPERTY_ORIGINAL_SENDER_TYPE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the JMS plugin propagates the originalSender/finalRecipient property type attribute
 * and that strict originalUser matching (type:value) works end-to-end.
 */
public class OriginalUserTypeAndValueMatchIT extends AbstractJMSPluginTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(OriginalUserTypeAndValueMatchIT.class);

    private static final String ORIGINAL_USER_PROPERTY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    private static final String STRICT_ORIGINAL_USER_MATCH_PROPERTY = "domibus.auth.originalUser.matchTypeAndValue.enabled";
    private static final String ORIGINAL_SENDER_VALUE = "C1";
    private static final String FINAL_RECIPIENT_VALUE = "C4";
    private static final String TYPED_ORIGINAL_USER = ORIGINAL_USER_PROPERTY_TYPE + ":" + ORIGINAL_SENDER_VALUE;
    private static final String TYPED_FINAL_RECIPIENT_USER = ORIGINAL_USER_PROPERTY_TYPE + ":" + FINAL_RECIPIENT_VALUE;

    @Autowired
    private UserMessageService userMessageService;

    @Autowired
    private UserMessageSecurityService userMessageSecurityService;

    @Autowired
    private JMSMessageTransformer jmsMessageTransformer;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private JMSMessageUtil jmsMessageUtil;

    @Autowired
    private eu.domibus.test.PModeUtil pModeUtil;

    private String originalStrictMatchValue;
    private String submittedMessageId;

    @BeforeEach
    public void before() throws IOException, XmlProcessingException {
        super.before();
        pModeUtil.uploadPmode();
        jmsMessageUtil.consumeMessagesSafely(JMS_BACKEND_REPLY_QUEUE_NAME, 3);
        originalStrictMatchValue = Objects.requireNonNullElse(
                domibusPropertyProvider.getProperty(STRICT_ORIGINAL_USER_MATCH_PROPERTY), "");
        setStrictOriginalUserMatchProperty("true");
    }

    @AfterEach
    public void cleanUp() {
        setStrictOriginalUserMatchProperty(originalStrictMatchValue);
        SecurityContextHolder.clearContext();
        if (submittedMessageId != null) {
            itTestsService.deleteAllMessages(submittedMessageId);
            submittedMessageId = null;
        }
        deleteAllMessages();
    }

    @Test
    public void sendMessageWithTypedOriginalSender_roleUserMatchesWithTypeAndValue() throws Exception {
        submittedMessageId = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasPropertyWithType(userMessage, MessageConstants.ORIGINAL_SENDER, ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "originalSender property should be stored with separate type and value");

        authenticatePluginUser(TYPED_ORIGINAL_USER);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with originalUser [{}] was authorized for message [{}]", TYPED_ORIGINAL_USER, submittedMessageId);
    }

    @Test
    public void sendMessageWithTypedOriginalSender_valueOnlyRoleUserIsDenied() throws Exception {
        submittedMessageId = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage),
                "Plugin user with value-only originalUser should be denied when strict matching is enabled");

        LOG.debug("Plugin user with value-only originalUser was correctly denied: {}", exception.getMessage());
    }

    @Test
    public void sendMessageWithTypedOriginalSender_legacyModeValueOnlyIsAuthorized() throws Exception {
        setStrictOriginalUserMatchProperty("false");
        submittedMessageId = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized in legacy mode for message [{}]", submittedMessageId);
    }

    @Test
    public void sendMessageWithTypedOriginalSender_adminUserIsAuthorizedWithoutOriginalUser() throws Exception {
        submittedMessageId = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);

        authenticateAdminUser();

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Admin user without originalUser was authorized for message [{}]", submittedMessageId);
    }

    @Test
    public void sendMessageWithTypedFinalRecipient_roleUserMatchesWithTypeAndValue() throws Exception {
        submittedMessageId = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasPropertyWithType(userMessage, MessageConstants.FINAL_RECIPIENT, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "finalRecipient property should be stored with separate type and value");

        authenticatePluginUser(TYPED_FINAL_RECIPIENT_USER);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with originalUser [{}] was authorized for message [{}]", TYPED_FINAL_RECIPIENT_USER, submittedMessageId);
    }

    @Test
    public void sendMessageWithTypedOriginalSender_typeMismatchWithSameValueIsDenied() throws Exception {
        String mismatchedTypedUser = "urn:oasis:names:tc:ebcore:partyid-type:iso6523:0088:C1";
        submittedMessageId = submitMessage(ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);

        authenticatePluginUser(mismatchedTypedUser);

        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage),
                "Plugin user with mismatched type but same value should be denied when strict matching is enabled");

        LOG.debug("Plugin user with mismatched type was correctly denied: {}", exception.getMessage());
    }

    @Test
    public void sendMessageWithBlankOriginalSenderType_valueOnlyIsAuthorizedInStrictMode() throws Exception {
        submittedMessageId = submitMessage(ORIGINAL_SENDER_VALUE, null, FINAL_RECIPIENT_VALUE, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasPropertyWithType(userMessage, MessageConstants.ORIGINAL_SENDER, ORIGINAL_SENDER_VALUE, null),
                "originalSender property should be stored without type");

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized for blank-typed originalSender in strict mode for message [{}]", submittedMessageId);
    }

    private String submitMessage(String originalSender, String originalSenderType, String finalRecipient, String finalRecipientType) throws Exception {
        Submission submission = submissionUtil.createSubmission(UUID.randomUUID() + "@domibus.eu");
        final MapMessage mapMessage = new ActiveMQMapMessage();
        mapMessage.setStringProperty(PROPERTY_ORIGINAL_SENDER, originalSender);
        mapMessage.setStringProperty(PROPERTY_ORIGINAL_SENDER_TYPE, originalSenderType);
        mapMessage.setStringProperty(PROPERTY_FINAL_RECIPIENT, finalRecipient);
        mapMessage.setStringProperty(PROPERTY_FINAL_RECIPIENT_TYPE, finalRecipientType);
        jmsMessageTransformer.transformFromSubmission(submission, mapMessage);

        String messageId = mapMessage.getStringProperty(MESSAGE_ID);
        mapMessage.setStringProperty(JMS_BACKEND_MESSAGE_TYPE_PROPERTY_KEY, MESSAGE_TYPE_SUBMIT);

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        jmsPlugin.receiveMessage(mapMessage);
        itTestsService.setJmsManager(savedJmsManagerField);

        List<jakarta.jms.Message> messages = jmsMessageUtil.consumeMessages(JMS_BACKEND_REPLY_QUEUE_NAME, 2);
        assertNotNull(messages);
        assertTrue(messages.stream().anyMatch(msg -> {
            try {
                return MESSAGE_TYPE_SUBMIT_RESPONSE.equals(msg.getStringProperty(JMS_BACKEND_MESSAGE_TYPE_PROPERTY_KEY))
                        && messageId.equals(msg.getStringProperty(MESSAGE_ID));
            } catch (Exception e) {
                return false;
            }
        }), "Submit response notification should contain the message id");
        assertTrue(messages.stream().anyMatch(msg -> {
            try {
                return MESSAGE_TYPE_SEND_SUCCESS.equals(msg.getStringProperty(JMS_BACKEND_MESSAGE_TYPE_PROPERTY_KEY))
                        && messageId.equals(msg.getStringProperty(MESSAGE_ID));
            } catch (Exception e) {
                return false;
            }
        }), "Send success notification should contain the message id");

        return messageId;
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
