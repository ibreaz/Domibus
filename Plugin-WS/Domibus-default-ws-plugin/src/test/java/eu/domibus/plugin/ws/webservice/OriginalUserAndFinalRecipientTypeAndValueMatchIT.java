package eu.domibus.plugin.ws.webservice;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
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
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.plugin.ws.AbstractWSPluginTestIT;
import eu.domibus.plugin.ws.generated.body.SubmitRequest;
import eu.domibus.plugin.ws.generated.body.SubmitResponse;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.Messaging;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the WS plugin propagates the originalSender property type attribute
 * and that strict originalUser matching (type:value) works end-to-end.
 */
public class OriginalUserAndFinalRecipientTypeAndValueMatchIT extends AbstractWSPluginTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(OriginalUserAndFinalRecipientTypeAndValueMatchIT.class);

    private static final String ORIGINAL_USER_PROPERTY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    private static final String STRICT_ORIGINAL_USER_MATCH_PROPERTY = "domibus.auth.originalUser.matchTypeAndValue.enabled";
    private static final String ORIGINAL_SENDER_VALUE = "C1";
    private static final String TYPED_ORIGINAL_USER = ORIGINAL_USER_PROPERTY_TYPE + ":" + ORIGINAL_SENDER_VALUE;

    @Autowired
    private UserMessageService userMessageService;

    @Autowired
    private UserMessageSecurityService userMessageSecurityService;

    private String originalStrictMatchValue;
    private String submittedMessageId;

    @BeforeEach
    public void before(WireMockRuntimeInfo wmRuntimeInfo) throws IOException, XmlProcessingException {
        uploadPmode(wmRuntimeInfo.getHttpPort());
        originalStrictMatchValue = Objects.requireNonNullElse(
                domibusPropertyProvider.getProperty(STRICT_ORIGINAL_USER_MATCH_PROPERTY), "");
        setStrictOriginalUserMatchProperty("true");
    }

    @Override
    @AfterEach
    public void clean() {
        setStrictOriginalUserMatchProperty(originalStrictMatchValue);
        SecurityContextHolder.clearContext();
        if (submittedMessageId != null) {
            itTestsService.deleteAllMessages(submittedMessageId);
        }
        super.clean();
    }

    @Test
    public void submitMessageWithTypedOriginalSender_roleUserMatchesWithTypeAndValue() throws Exception {
        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref);
        Messaging ebMSHeaderInfo = createMessageHeaderWsWithTypedOriginalSender(payloadHref);

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        super.prepareSendMessage("validAS4Response.xml",
                Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"),
                Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        itTestsService.setJmsManager(savedJmsManagerField);

        assertNotNull(response);
        assertNotNull(response.getMessageID());
        assertEquals(1, response.getMessageID().size());
        submittedMessageId = response.getMessageID().get(0);

        domibusConditionUtil.waitUntilMessageIsAcknowledged(submittedMessageId);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasOriginalSenderWithType(userMessage, ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "originalSender property should be stored with separate type and value");

        authenticatePluginUser(TYPED_ORIGINAL_USER);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with originalUser [{}] was authorized for message [{}]", TYPED_ORIGINAL_USER, submittedMessageId);
    }

    @Test
    public void submitMessageWithTypedOriginalSender_roleUserWithValueOnlyIsDenied() throws Exception {
        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref);
        Messaging ebMSHeaderInfo = createMessageHeaderWsWithTypedOriginalSender(payloadHref);

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        super.prepareSendMessage("validAS4Response.xml",
                Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"),
                Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        itTestsService.setJmsManager(savedJmsManagerField);

        assertNotNull(response);
        assertNotNull(response.getMessageID());
        assertEquals(1, response.getMessageID().size());
        submittedMessageId = response.getMessageID().get(0);

        domibusConditionUtil.waitUntilMessageIsAcknowledged(submittedMessageId);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasOriginalSenderWithType(userMessage, ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "originalSender property should be stored with separate type and value");

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage),
                "Plugin user with value-only originalUser should be denied when strict matching is enabled");

        LOG.debug("Plugin user with value-only originalUser was correctly denied: {}", exception.getMessage());
    }

    @Test
    public void submitMessageWithTypedOriginalSender_legacyModeValueOnlyIsAuthorized() throws Exception {
        setStrictOriginalUserMatchProperty("false");

        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref);
        Messaging ebMSHeaderInfo = createMessageHeaderWsWithTypedOriginalSender(payloadHref);

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        super.prepareSendMessage("validAS4Response.xml",
                Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"),
                Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        itTestsService.setJmsManager(savedJmsManagerField);

        assertNotNull(response);
        assertNotNull(response.getMessageID());
        assertEquals(1, response.getMessageID().size());
        submittedMessageId = response.getMessageID().get(0);

        domibusConditionUtil.waitUntilMessageIsAcknowledged(submittedMessageId);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasOriginalSenderWithType(userMessage, ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "originalSender property should be stored with separate type and value");

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized in legacy mode for message [{}]", submittedMessageId);
    }

    @Test
    public void submitMessageWithTypedOriginalSender_adminUserIsAuthorizedWithoutOriginalUser() throws Exception {
        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref);
        Messaging ebMSHeaderInfo = createMessageHeaderWsWithTypedOriginalSender(payloadHref);

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        super.prepareSendMessage("validAS4Response.xml",
                Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"),
                Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        itTestsService.setJmsManager(savedJmsManagerField);

        assertNotNull(response);
        assertNotNull(response.getMessageID());
        assertEquals(1, response.getMessageID().size());
        submittedMessageId = response.getMessageID().get(0);

        domibusConditionUtil.waitUntilMessageIsAcknowledged(submittedMessageId);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasOriginalSenderWithType(userMessage, ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "originalSender property should be stored with separate type and value");

        authenticateAdminUser();

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Admin user without originalUser was authorized for message [{}]", submittedMessageId);
    }

    @Test
    public void submitMessageWithTypedFinalRecipient_roleUserMatchesWithTypeAndValue() throws Exception {
        String finalRecipientValue = "C4";
        String finalRecipientType = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
        String typedFinalRecipientUser = finalRecipientType + ":" + finalRecipientValue;

        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref);
        Messaging ebMSHeaderInfo = createMessageHeaderWs(payloadHref);
        ebMSHeaderInfo.getUserMessage().getMessageProperties().getProperty().stream()
                .filter(property -> MessageLogInfoFilter.FINAL_RECIPIENT.equals(property.getName()))
                .forEach(property -> {
                    property.setValue(finalRecipientValue);
                    property.setType(finalRecipientType);
                });

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        super.prepareSendMessage("validAS4Response.xml",
                Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"),
                Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        itTestsService.setJmsManager(savedJmsManagerField);

        assertNotNull(response);
        assertNotNull(response.getMessageID());
        assertEquals(1, response.getMessageID().size());
        submittedMessageId = response.getMessageID().get(0);

        domibusConditionUtil.waitUntilMessageIsAcknowledged(submittedMessageId);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasPropertyWithType(userMessage, MessageLogInfoFilter.FINAL_RECIPIENT, finalRecipientValue, finalRecipientType),
                "finalRecipient property should be stored with separate type and value");

        authenticatePluginUser(typedFinalRecipientUser);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with originalUser [{}] was authorized for message [{}]", typedFinalRecipientUser, submittedMessageId);
    }

    @Test
    public void submitMessageWithTypedOriginalSender_typeMismatchWithSameValueIsDenied() throws Exception {
        String mismatchedTypedUser = "urn:oasis:names:tc:ebcore:partyid-type:iso6523:0088:C1";

        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref);
        Messaging ebMSHeaderInfo = createMessageHeaderWsWithTypedOriginalSender(payloadHref);

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        super.prepareSendMessage("validAS4Response.xml",
                Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"),
                Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        itTestsService.setJmsManager(savedJmsManagerField);

        assertNotNull(response);
        assertNotNull(response.getMessageID());
        assertEquals(1, response.getMessageID().size());
        submittedMessageId = response.getMessageID().get(0);

        domibusConditionUtil.waitUntilMessageIsAcknowledged(submittedMessageId);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasOriginalSenderWithType(userMessage, ORIGINAL_SENDER_VALUE, ORIGINAL_USER_PROPERTY_TYPE),
                "originalSender property should be stored with separate type and value");

        authenticatePluginUser(mismatchedTypedUser);

        AuthenticationException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AuthenticationException.class,
                () -> userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage),
                "Plugin user with mismatched type but same value should be denied when strict matching is enabled");

        LOG.debug("Plugin user with mismatched type was correctly denied: {}", exception.getMessage());
    }

    @Test
    public void submitMessageWithBlankOriginalSenderType_valueOnlyIsAuthorizedInStrictMode() throws Exception {
        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref);
        Messaging ebMSHeaderInfo = createMessageHeaderWs(payloadHref);
        ebMSHeaderInfo.getUserMessage().getMessageProperties().getProperty().stream()
                .filter(property -> MessageLogInfoFilter.ORIGINAL_SENDER.equals(property.getName()))
                .forEach(property -> {
                    property.setValue(ORIGINAL_SENDER_VALUE);
                    property.setType(null);
                });

        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);
        super.prepareSendMessage("validAS4Response.xml",
                Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"),
                Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        itTestsService.setJmsManager(savedJmsManagerField);

        assertNotNull(response);
        assertNotNull(response.getMessageID());
        assertEquals(1, response.getMessageID().size());
        submittedMessageId = response.getMessageID().get(0);

        domibusConditionUtil.waitUntilMessageIsAcknowledged(submittedMessageId);

        UserMessage userMessage = userMessageService.getMessageEntity(submittedMessageId, MSHRole.SENDING);
        assertNotNull(userMessage);
        assertTrue(hasOriginalSenderWithType(userMessage, ORIGINAL_SENDER_VALUE, null),
                "originalSender property should be stored without type");

        authenticatePluginUser(ORIGINAL_SENDER_VALUE);

        userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

        LOG.debug("Plugin user with value-only originalUser was authorized for blank-typed originalSender in strict mode for message [{}]", submittedMessageId);
    }

    private Messaging createMessageHeaderWsWithTypedOriginalSender(String payloadHref) {
        return createMessageHeaderWsWithTypedOriginalSender(payloadHref, "text/xml");
    }

    private Messaging createMessageHeaderWsWithTypedOriginalSender(String payloadHref, String mimeType) {
        Messaging ebMSHeaderInfo = createMessageHeaderWs(payloadHref, mimeType);
        ebMSHeaderInfo.getUserMessage().getMessageProperties().getProperty().stream()
                .filter(property -> MessageLogInfoFilter.ORIGINAL_SENDER.equals(property.getName()))
                .forEach(property -> {
                    property.setValue(ORIGINAL_SENDER_VALUE);
                    property.setType(ORIGINAL_USER_PROPERTY_TYPE);
                });
        return ebMSHeaderInfo;
    }

    private boolean hasOriginalSenderWithType(UserMessage userMessage, String expectedValue, String expectedType) {
        return hasPropertyWithType(userMessage, MessageLogInfoFilter.ORIGINAL_SENDER, expectedValue, expectedType);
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
