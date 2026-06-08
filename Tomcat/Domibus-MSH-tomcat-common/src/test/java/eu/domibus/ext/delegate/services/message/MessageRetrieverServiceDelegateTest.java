package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.MessageStatus;
import eu.domibus.messaging.DuplicateMessageException;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.handler.MessageRetriever;
import mockit.Expectations;
import mockit.Injectable;
import mockit.Tested;
import mockit.Verifications;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class MessageRetrieverServiceDelegateTest {
    private static final String MESS_ID = UUID.randomUUID().toString();

    @Tested
    MessageRetrieverServiceDelegate messageRetrieverServiceDelegate;

    @Injectable
    private MessageRetriever messageRetriever;

    @Injectable
    private UserMessageSecurityService userMessageSecurityService;

    @Injectable
    private AuthUtils authUtils;

    @Injectable
    private UserMessageService userMessageService;

    @Test
    public void testDownloadMessageAuthUserNok() {
        UserMessage userMessage = new UserMessage();
        String messageId = "message-id";
        MessageRetriever messageRetriever = mock(MessageRetriever.class);
        AuthUtils authUtils = mock(AuthUtils.class);
        UserMessageService userMessageService = mock(UserMessageService.class);
        MessageRetrieverServiceDelegate delegate = new MessageRetrieverServiceDelegate(
                messageRetriever,
                mock(UserMessageSecurityService.class),
                authUtils,
                userMessageService
        ) {
            @Override
            protected void checkMessageAuthorization(UserMessage userMessage) {
                throw new AuthenticationException("You are not allowed to handle this message");
            }
        };

        when(authUtils.isUnsecureLoginAllowed()).thenReturn(false);
        when(userMessageService.getByMessageId(messageId)).thenReturn(userMessage);

        try {
            delegate.checkMessageAuthorization(messageId);
            Assertions.fail("It should throw AuthenticationException");
        } catch (AuthenticationException adEx) {
            assertTrue(adEx.getMessage().contains("You are not allowed to handle this message"));
        }

        verify(authUtils).checkHasAdminRoleOrUserRoleWithOriginalUser();

    }

    @Test
    public void testGetStatus() throws MessageNotFoundException, DuplicateMessageException {
        // Given
        new Expectations() {{
            messageRetriever.getStatus(MESS_ID);
            result = MessageStatus.ACKNOWLEDGED;
        }};

        // When
        final eu.domibus.common.MessageStatus status = messageRetrieverServiceDelegate.getStatus(MESS_ID);

        Assertions.assertEquals(eu.domibus.common.MessageStatus.ACKNOWLEDGED, status);

        new Verifications() {{
            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(MESS_ID);
            times = 1;
        }};

    }

    @Test
    public void testGetStatusAccessDenied() throws MessageNotFoundException, DuplicateMessageException {
        // Given
        new Expectations() {{
            userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(MESS_ID);
            result = new AuthenticationException("");
        }};

        // When
        eu.domibus.common.MessageStatus status = null;
        try {
            status = messageRetrieverServiceDelegate.getStatus(MESS_ID);
            Assertions.fail("It should throw AuthenticationException");
        } catch (AuthenticationException ex) {
            // ok
        }

        Assertions.assertNull(status);

    }
}
