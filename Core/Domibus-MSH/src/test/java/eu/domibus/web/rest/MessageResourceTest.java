package eu.domibus.web.rest;

import eu.domibus.api.messaging.MessagingException;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.usermessage.UserMessageRestoreService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.message.MessagesLogInternalService;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.converter.MessageConverterService;
import eu.domibus.web.rest.error.ErrorHandlerService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageResourceTest {

    @InjectMocks
    MessageResource messageResource;

    @Mock
    UserMessageService userMessageService;

    @Mock
    MessageConverterService messageConverterService;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private AuditService auditService;

    @Mock
    MessagesLogInternalService messagesLogService;

    @Mock
    ErrorHandlerService errorHandlerService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private UserMessageRestoreService userMessageDefaultRestoreService;

    @Mock
    RequestFilterUtils requestFilterUtils;

    @Mock
    AuthUtils authUtils;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testDownloadZipped() throws IOException {

        ResponseEntity<ByteArrayResource> responseEntity = null;
        try {
            // When
            responseEntity = messageResource.downloadUserMessage("messageId", MSHRole.SENDING);
        } catch (IOException | MessageNotFoundException e) {
            // NOT Then :)
            Assertions.fail("Exception in zipFiles method");
        }

        // Then
        Assertions.assertNotNull(responseEntity);
        Assertions.assertEquals(HttpStatus.OK, responseEntity.getStatusCode());
        Assertions.assertEquals("application/zip", responseEntity.getHeaders().get("Content-Type").get(0));
        Assertions.assertEquals("attachment; filename=messageId.zip", responseEntity.getHeaders().get("content-disposition").get(0));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testReSend() {
        String messageId = UUID.randomUUID().toString();
        messageResource.resend(messageId);
        final String messageIdActual;
        final String messageIdActual1;
        verify(userMessageDefaultRestoreService).resendEnqueuedFailedOrWaitingMessage(messageIdActual = any());
        Assertions.assertEquals(messageId, messageIdActual);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getByteArrayResourceResponseEntity_empty() {
        String messageId = "messageId";
//        new Expectations() {{
//            userMessageService.getMessageEnvelopesAsZip(messageId, MSHRole.SENDING);
//            result = new MessagingException("Message envelopes are not available for download for message id: " + messageId, null);
//        }};

        Assertions.assertThrows(MessagingException.class,
                () -> messageResource.getByteArrayResourceResponseEntity(messageId, MSHRole.SENDING));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getByteArrayResourceResponseEntity() {
        String messageId = "messageId";
        byte[] content = {1, 2, 3, 4};

        ResponseEntity<ByteArrayResource> result = messageResource.getByteArrayResourceResponseEntity(messageId, MSHRole.SENDING);
        Assertions.assertEquals(HttpStatus.OK, result.getStatusCode());
        Assertions.assertEquals(content, result.getBody().getByteArray());
        Assertions.assertEquals("application/zip", result.getHeaders().get("Content-Type").get(0));
    }

}
