package eu.domibus.core.message;

import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserMessageSecurityDefaultServiceTest {

    @InjectMocks
    UserMessageSecurityDefaultService userMessageSecurityDefaultService;

    @Mock
    UserMessageService userMessageService;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    AuthUtils authUtils;

    @Mock
    UserMessageServiceHelper userMessageServiceHelper;


    @Test
    public void testCheckMessageAuthorizationWithNonExistingMessage() {
        final String messageId = "1";
        when(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(null);
        Assertions.assertThrows(MessageNotFoundException.class,
                () -> userMessageSecurityDefaultService.checkMessageAuthorizationWithUnsecureLoginAllowed(messageId, MSHRole.RECEIVING));
    }

    @Test
    public void testCheckMessageAuthorizationWithExistingMessage(@Mock UserMessage userMessage) {
        final String messageId = "1";
        when(userMessageDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(userMessage);

        UserMessageSecurityDefaultService spyService = spy(userMessageSecurityDefaultService);

        spyService.checkMessageAuthorizationWithUnsecureLoginAllowed(messageId, MSHRole.RECEIVING);

        verify(spyService).checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);

    }

    @Test
    public void testValidateOriginalUserOK_finalRecipient(@Mock final UserMessage userMessage) {
        String originalUser = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4";
        String other = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1";
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(false);
        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(originalUser);
        when(userMessageServiceHelper.getPropertyValue(userMessage, MessageConstants.ORIGINAL_SENDER)).thenReturn(other);
        when(userMessageServiceHelper.getPropertyValue(userMessage, MessageConstants.FINAL_RECIPIENT)).thenReturn(originalUser);

        userMessageSecurityDefaultService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
    }

    @Test
    public void testValidateOriginalUserOK_originalSender(@Mock final UserMessage userMessage) {
        String originalUser = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4";
        String other = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1";
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(false);
        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(originalUser);
        when(userMessageServiceHelper.getPropertyValue(userMessage, MessageConstants.ORIGINAL_SENDER)).thenReturn(originalUser);

        userMessageSecurityDefaultService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
    }

    @Test
    public void testValidateOriginalUserOK_admin(@Mock final UserMessage userMessage) {

        when(authUtils.isUnsecureLoginAllowed()).thenReturn(false);

        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(null);

        userMessageSecurityDefaultService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage);
    }

    @Test
    void validateUserAccess_noAccess(@Mock final UserMessage userMessage) {
        String originalUser = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4";
        String other = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1";
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(false);
        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(originalUser);
        when(userMessageServiceHelper.getPropertyValue(userMessage, MessageConstants.ORIGINAL_SENDER)).thenReturn(other);
        when(userMessageServiceHelper.getPropertyValue(userMessage, MessageConstants.FINAL_RECIPIENT)).thenReturn(other);
        Assertions.assertThrows(AuthenticationException.class,
                () -> userMessageSecurityDefaultService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage));
    }

}
