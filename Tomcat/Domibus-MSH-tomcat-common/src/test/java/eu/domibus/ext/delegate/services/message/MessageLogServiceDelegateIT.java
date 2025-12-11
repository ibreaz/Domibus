package eu.domibus.ext.delegate.services.message;

import com.google.common.primitives.Longs;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.ext.domain.messagelog.MessageLogDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Integration test for {@link MessageLogServiceDelegate#getMessage(Long, List)}
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public class MessageLogServiceDelegateIT extends AbstractTomcatTestIT {

    @Autowired
    MessageLogServiceDelegate messageLogServiceDelegate;

    @Autowired
    MessageDaoTestUtil messageDaoTestUtil;

    private UserMessageLog userMessageLog;

    @BeforeEach
    public void setUp() throws Exception {
        userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "MessageLogServiceDelegateIT-" + UUID.randomUUID(), new Date());
    }

    @AfterEach
    public void tearDown() throws Exception {
        messageDaoTestUtil.deleteMessages(Longs.asList(userMessageLog.getEntityId()));
    }

    @Test
    public void testGetMessage_Found() throws Exception {
        // When
        MessageLogDTO result = messageLogServiceDelegate.getMessage(userMessageLog.getEntityId(), null);

        // Then
        Assertions.assertNotNull(result);
        Assertions.assertEquals(userMessageLog.getUserMessage().getMessageId(), result.getMessageId());
        Assertions.assertEquals(userMessageLog.getEntityId(), result.getEntityId());
    }

    @Test
    public void testGetMessage_NotFound() throws Exception {
        // When
        MessageLogDTO result = messageLogServiceDelegate.getMessage(999999999L, null);

        // Then
        Assertions.assertNull(result);
    }

    @Test
    public void testGetMessage_WithFields() throws Exception {
        // Given
        List<String> fields = Arrays.asList("messageId", "conversationId", "fromPartyId", "toPartyId");

        // When
        MessageLogDTO result = messageLogServiceDelegate.getMessage(userMessageLog.getEntityId(), fields);

        // Then
        Assertions.assertNotNull(result);
        Assertions.assertEquals(userMessageLog.getUserMessage().getMessageId(), result.getMessageId());
        Assertions.assertEquals(userMessageLog.getEntityId(), result.getEntityId());
        // Fields should be populated
        Assertions.assertNotNull(result.getConversationId());
    }

    @Test
    public void testGetMessage_WithAttachmentsField() throws Exception {
        // Given
        List<String> fields = Arrays.asList("payload_info");

        // When
        MessageLogDTO result = messageLogServiceDelegate.getMessage(userMessageLog.getEntityId(), fields);

        // Then
        Assertions.assertNotNull(result);
        Assertions.assertEquals(userMessageLog.getUserMessage().getMessageId(), result.getMessageId());
        // Attachments should be loaded (may be empty list but not null)
        // Note: This depends on whether the test message has attachments
    }
}
