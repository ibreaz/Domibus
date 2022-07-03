package eu.domibus.core.message;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.ebms3.common.model.UserMessage;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@Service
public class UserMessageSecurityDefaultService implements UserMessageSecurityService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageSecurityDefaultService.class);

    protected AuthUtils authUtils;
    protected UserMessageService userMessageService;
    protected UserMessageDefaultServiceHelper userMessageServiceHelper;
    protected MessagingDao messagingDao;

    public UserMessageSecurityDefaultService(AuthUtils authUtils,
                                             UserMessageService userMessageService,
                                             MessagingDao messagingDao,
                                             UserMessageDefaultServiceHelper userMessageServiceHelper) {
        this.authUtils = authUtils;
        this.userMessageService = userMessageService;
        this.messagingDao = messagingDao;
        this.userMessageServiceHelper = userMessageServiceHelper;
    }

    @Override
    public void checkMessageAuthorization(String messageId) throws AuthenticationException {
        /* unsecured login allowed */
        if (authUtils.isUnsecureLoginAllowed()) {
            LOG.debug("Unsecured login is allowed");
            UserMessage userMessage = messagingDao.findUserMessageByMessageId(messageId);
            if (userMessage == null) {
                throw new MessageNotFoundException(messageId);
            }
            validateUserAccess(userMessage);
            return;
        }
        final String finalRecipient = userMessageService.getFinalRecipient(messageId);

        checkAuthorization(finalRecipient);
    }

    @Override
    public void checkAuthorization(String finalRecipient) throws AuthenticationException {

        /* unsecured login allowed */
        if (authUtils.isUnsecureLoginAllowed()) {
            LOG.debug("Unsecured login is allowed");
            return;
        }

        final String originalUserFromSecurityContext = authUtils.getOriginalUserFromSecurityContext();
        LOG.debug("The finalRecipient of the message is [{}] ", finalRecipient);
        if (StringUtils.isEmpty(originalUserFromSecurityContext)) {
            LOG.debug("finalRecipient from the security context is empty, user has permission to access finalRecipient [{}]", finalRecipient);
            return;
        }
        if (StringUtils.equals(finalRecipient, originalUserFromSecurityContext)) {
            LOG.debug("The provided finalRecipient [{}] is the same as the user's finalRecipient", finalRecipient);
        } else {
            LOG.securityInfo(DomibusMessageCode.SEC_UNAUTHORIZED_MESSAGE_ACCESS, originalUserFromSecurityContext, finalRecipient);
            throw new AuthenticationException("You are not allowed to access messages for finalRecipient [" + finalRecipient + "]. You are authorized as [" + originalUserFromSecurityContext + "]");
        }
    }

    @Override
    public String getOriginalUserFromSecurityContext() throws AuthenticationException {
        return authUtils.getOriginalUserFromSecurityContext();
    }

    public void validateUserAccess(UserMessage userMessage) {
        String authOriginalUser = authUtils.getOriginalUser();
        List<String> propertyNames = new ArrayList<>();
        propertyNames.add(MessageConstants.ORIGINAL_SENDER);
        propertyNames.add(MessageConstants.FINAL_RECIPIENT);

        if (StringUtils.isBlank(authOriginalUser)) {
            LOG.trace("OriginalUser is [{}] is admin", authOriginalUser);
            return;
        }

        LOG.trace("OriginalUser is [{}] not admin", authOriginalUser);

        /*  check the message belongs to the authenticated user */
        boolean found = false;
        for (String propertyName : propertyNames) {
            String originalUser = userMessageServiceHelper.getOriginalUser(userMessage, propertyName);
            if (StringUtils.equalsIgnoreCase(originalUser, authOriginalUser)) {
                found = true;
                break;
            }
        }
        if (!found) {
            LOG.debug("Could not validate originalUser for [{}]", authOriginalUser);
            throw new AuthenticationException("You are not allowed to handle this message [" + userMessage.getMessageInfo().getMessageId() + "]. You are authorized as [" + authOriginalUser + "]");
        }
        LOG.trace("Could validate originalUser for [{}]", authOriginalUser);
    }
}
