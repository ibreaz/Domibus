package eu.domibus.core.message;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.security.OutOfScopeMessageAccessException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_AUTH_ORIGINAL_USER_MATCH_TYPE_AND_VALUE_ENABLED;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@Service
public class UserMessageSecurityDefaultService implements UserMessageSecurityService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageSecurityDefaultService.class);

    protected final AuthUtils authUtils;
    protected final DomibusPropertyProvider domibusPropertyProvider;
    protected final UserMessageServiceHelper userMessageServiceHelper;
    protected final UserMessageDao userMessageDao;

    public UserMessageSecurityDefaultService(AuthUtils authUtils, UserMessageServiceHelper userMessageServiceHelper, UserMessageDao userMessageDao) {
        this(authUtils, null, userMessageServiceHelper, userMessageDao);
    }

    @Autowired
    public UserMessageSecurityDefaultService(AuthUtils authUtils, DomibusPropertyProvider domibusPropertyProvider, UserMessageServiceHelper userMessageServiceHelper, UserMessageDao userMessageDao) {
        this.authUtils = authUtils;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.userMessageServiceHelper = userMessageServiceHelper;
        this.userMessageDao = userMessageDao;
    }

    /**
     * @param userMessage with set of {@link eu.domibus.api.model.MessageProperty}
     * @throws AuthenticationException if the authOriginalUser is not ORIGINAL_SENDER or FINAL_RECIPIENT of the {@link UserMessage}
     */
    @Override
    public void checkMessageAuthorization(UserMessage userMessage) throws AuthenticationException {
        doCheckMessageAuthorization(userMessage);
    }

    /**
     * @param userMessage with set of {@link eu.domibus.api.model.MessageProperty}
     * @throws AuthenticationException if the authOriginalUser is not ORIGINAL_SENDER or FINAL_RECIPIENT of the {@link UserMessage}
     */
    @Override
    public void checkMessageAuthorizationWithUnsecureLoginAllowed(UserMessage userMessage) throws AuthenticationException {
        /* unsecured login allowed */
        if (authUtils.isUnsecureLoginAllowed()) {
            LOG.debug("Unsecured login is allowed");
            return;
        }

        doCheckMessageAuthorization(userMessage);
    }

    @Override
    public void checkMessageAuthorizationWithUnsecureLoginAllowed(UserMessage userMessage, String propertyName) {
        /* unsecured login allowed */
        if (authUtils.isUnsecureLoginAllowed()) {
            LOG.debug("Unsecured login is allowed");
            return;
        }

        String authOriginalUser = authUtils.getOriginalUserWithUnsecureLoginAllowed();
        LOG.debug("Check authorization as [{}]", authOriginalUser == null ? "super user" : authOriginalUser);

        if (StringUtils.isBlank(authOriginalUser)) {
            return;
        }
        LOG.trace("OriginalUser is [{}] not admin", authOriginalUser);
        /* check the message belongs to the authenticated user */
        if (!matchesOriginalUser(userMessage, propertyName, authOriginalUser)) {
            String originalUser = userMessageServiceHelper.getPropertyValue(userMessage, propertyName);
            String originalUserType = userMessageServiceHelper.getPropertyType(userMessage, propertyName);
            LOG.debug("Could not validate originalUser. User [{}] is trying to submit/access a message having the originalUser [{}] and type [{}]", authOriginalUser, originalUser, originalUserType);
            throw new OutOfScopeMessageAccessException("You are not allowed to handle this message [" + userMessage.getMessageId() + "].. You are authorized as [" + authOriginalUser + "]");
        }
    }

    @Override
    public void checkMessageAuthorizationWithUnsecureLoginAllowed(final Long messageEntityId) {
        UserMessage userMessage = userMessageDao.findByEntityId(messageEntityId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageEntityId);
        }
        checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
    }

    @Override
    public void checkMessageAuthorization(String messageId, MSHRole mshRole) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId, mshRole);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageId, mshRole);
        }
        doCheckMessageAuthorization(userMessage);
    }

    // we keep this for back-ward compatibility for ext services
    @Override
    public void checkMessageAuthorizationWithUnsecureLoginAllowed(String messageId) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageId);
        }
        checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
    }

    public void checkMessageAuthorizationWithUnsecureLoginAllowed(String messageId, MSHRole mshRole) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId, mshRole);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageId, mshRole);
        }
        checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
    }

    // we keep this for back-ward compatibility for ext services
    @Override
    public void checkMessageAuthorization(String messageId) {
        UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageId);
        }

        doCheckMessageAuthorization(userMessage);
    }

    protected void doCheckMessageAuthorization(UserMessage userMessage) {
        String authOriginalUser = authUtils.getOriginalUserOrNullIfAdmin();
        List<String> propertyNames = new ArrayList<>();
        propertyNames.add(MessageConstants.ORIGINAL_SENDER);
        propertyNames.add(MessageConstants.FINAL_RECIPIENT);

        if (StringUtils.isBlank(authOriginalUser)) {
            LOG.trace("OriginalUser is [{}] is admin", authOriginalUser);
            return;
        }

        LOG.trace("OriginalUser is [{}] not admin", authOriginalUser);

        /* check the message belongs to the authenticated user */
        boolean found = false;
        for (String propertyName : propertyNames) {
            if (matchesOriginalUser(userMessage, propertyName, authOriginalUser)) {
                found = true;
                break;
            }
        }
        if (!found) {
            LOG.debug("Could not validate originalUser for [{}]", authOriginalUser);
            throw new OutOfScopeMessageAccessException("You are not allowed to handle this message [" + userMessage.getMessageId() + "]. You are authorized as [" + authOriginalUser + "]");
        }
        LOG.trace("Could validate originalUser for [{}]", authOriginalUser);
    }

    protected boolean matchesOriginalUser(UserMessage userMessage, String propertyName, String authOriginalUser) {
        String propertyValue = userMessageServiceHelper.getPropertyValue(userMessage, propertyName);
        String propertyType = userMessageServiceHelper.getPropertyType(userMessage, propertyName);
        return matchesOriginalUser(propertyValue, propertyType, authOriginalUser);
    }

    protected boolean matchesOriginalUser(String propertyValue, String propertyType, String authOriginalUser) {
        if (StringUtils.isBlank(authOriginalUser) || StringUtils.isBlank(propertyValue)) {
            LOG.debug("Original user match skipped because authOriginalUser [{}] or propertyValue [{}] is blank", authOriginalUser, propertyValue);
            return false;
        }

        if (!isStrictOriginalUserMatchEnabled()) {
            boolean matches = StringUtils.equalsIgnoreCase(propertyValue, authOriginalUser);
            LOG.debug("Original user match evaluated in legacy mode for value [{}]: [{}]", propertyValue, matches);
            return matches;
        }

        if (StringUtils.isBlank(propertyType)) {
            boolean matches = StringUtils.equalsIgnoreCase(propertyValue, authOriginalUser);
            LOG.debug("Original user match evaluated in strict mode with blank property type for value [{}]: [{}]", propertyValue, matches);
            return matches;
        }

        String typedPropertyValue = propertyType + ":" + propertyValue;
        boolean matches = StringUtils.equalsIgnoreCase(typedPropertyValue, authOriginalUser);
        LOG.debug("Original user match evaluated in strict mode for typed value [{}]: [{}]", typedPropertyValue, matches);
        return matches;
    }

    protected boolean isStrictOriginalUserMatchEnabled() {
        return domibusPropertyProvider != null && domibusPropertyProvider.getBooleanProperty(DOMIBUS_AUTH_ORIGINAL_USER_MATCH_TYPE_AND_VALUE_ENABLED);
    }
}
