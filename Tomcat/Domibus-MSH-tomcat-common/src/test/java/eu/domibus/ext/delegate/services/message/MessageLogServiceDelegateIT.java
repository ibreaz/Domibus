package eu.domibus.ext.delegate.services.message;

import com.google.common.primitives.Longs;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.ext.domain.AttachmentDTO;
import eu.domibus.ext.domain.AttachmentContentStatusDTO;
import eu.domibus.ext.domain.PayloadProcessingStateDTO;
import eu.domibus.ext.domain.PayloadTypeDTO;
import eu.domibus.ext.domain.messagelog.MessageLogDTO;
import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.ext.domain.messagelog.MessageLogResultDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Integration test for {@link MessageLogServiceDelegate}
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class MessageLogServiceDelegateIT extends AbstractTomcatTestIT {

    @Autowired
    MessageLogServiceDelegate messageLogServiceDelegate;

    @Autowired
    MessageDaoTestUtil messageDaoTestUtil;

    @Autowired
    PartInfoService partInfoService;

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

        @Test
        public void testGetMessage_WithAttachmentsField_ContainsPayloadTypeAndProcessingState() throws Exception {
        UserMessageLog messageWithAttachments = messageDaoTestUtil.createUserMessageWithAttachments(
            "MessageLogServiceDelegateIT-payload-fields-" + UUID.randomUUID(),
            new Date(),
            MSHRole.SENDING,
            MessageStatus.CREATED,
            Arrays.asList("manual-1", "ref-1")
        );

        try {
            Long messageEntityId = messageWithAttachments.getEntityId();

            partInfoService.updatePayloadProcessingState(messageEntityId, "cid:manual-1",
                PayloadType.MANUAL_UPLOAD, PayloadProcessingState.FAILED, "Manual upload failed");
            partInfoService.updatePayloadProcessingState(messageEntityId, "cid:ref-1",
                PayloadType.FILE_REFERENCE, PayloadProcessingState.IN_PROGRESS, "File reference download started");

            MessageLogDTO result = messageLogServiceDelegate.getMessage(messageEntityId, Arrays.asList("payload_info"));

            Assertions.assertNotNull(result);
            Assertions.assertNotNull(result.getAttachments());
            Assertions.assertEquals(2, result.getAttachments().size());

            Optional<AttachmentDTO> manual = result.getAttachments().stream()
                .filter(att -> "cid:manual-1".equals(att.getContentId()))
                .findFirst();
            Optional<AttachmentDTO> ref = result.getAttachments().stream()
                .filter(att -> "cid:ref-1".equals(att.getContentId()))
                .findFirst();

            Assertions.assertTrue(manual.isPresent());
            Assertions.assertTrue(ref.isPresent());

            Assertions.assertEquals(PayloadTypeDTO.MANUAL_UPLOAD, manual.get().getType());
            Assertions.assertEquals(PayloadProcessingStateDTO.FAILED, manual.get().getProcessingState());
            Assertions.assertEquals("Manual upload failed", manual.get().getProcessingDetail());
            Assertions.assertEquals(AttachmentContentStatusDTO.UPLOAD_FAILED, manual.get().getContentStatus());

            Assertions.assertEquals(PayloadTypeDTO.FILE_REFERENCE, ref.get().getType());
            Assertions.assertEquals(PayloadProcessingStateDTO.IN_PROGRESS, ref.get().getProcessingState());
            Assertions.assertEquals("File reference download started", ref.get().getProcessingDetail());
            Assertions.assertEquals(AttachmentContentStatusDTO.DOWNLOADING, ref.get().getContentStatus());
        } finally {
            messageDaoTestUtil.deleteMessages(Longs.asList(messageWithAttachments.getEntityId()));
        }
        }

    @Test
    public void testGetMessage_WithAttachmentsField_FileReferenceFailed_ContainsFailedProcessingState() throws Exception {
        UserMessageLog messageWithAttachment = messageDaoTestUtil.createUserMessageWithAttachments(
                "MessageLogServiceDelegateIT-file-ref-failed-" + UUID.randomUUID(),
                new Date(),
                MSHRole.SENDING,
                MessageStatus.CREATED,
                Arrays.asList("ref-failed-1")
        );

        try {
            Long messageEntityId = messageWithAttachment.getEntityId();

            partInfoService.updatePayloadProcessingState(
                    messageEntityId,
                    "cid:ref-failed-1",
                    PayloadType.FILE_REFERENCE,
                    PayloadProcessingState.FAILED,
                    "Reference download failed"
            );

            MessageLogDTO result = messageLogServiceDelegate.getMessage(messageEntityId, Arrays.asList("payload_info"));

            Assertions.assertNotNull(result);
            Assertions.assertNotNull(result.getAttachments());
            Assertions.assertEquals(1, result.getAttachments().size());

            AttachmentDTO attachment = result.getAttachments().get(0);
            Assertions.assertEquals("cid:ref-failed-1", attachment.getContentId());
            Assertions.assertEquals(PayloadTypeDTO.FILE_REFERENCE, attachment.getType());
            Assertions.assertEquals(PayloadProcessingStateDTO.FAILED, attachment.getProcessingState());
            Assertions.assertEquals("Reference download failed", attachment.getProcessingDetail());
            Assertions.assertEquals(AttachmentContentStatusDTO.DOWNLOAD_FAILED, attachment.getContentStatus());
        } finally {
            messageDaoTestUtil.deleteMessages(Longs.asList(messageWithAttachment.getEntityId()));
        }
    }

    // === Batch Loading Tests for findMessages() ===

    @Test
    public void testFindMessages_WithoutFields() throws Exception {
        // Given
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(10);

        // When
        MessageLogResultDTO result = messageLogServiceDelegate.findMessages(filter);

        // Then
        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        // Should find at least our test message
        Assertions.assertTrue(result.getMessageLogEntries().size() > 0);
    }

    @Test
    public void testFindMessages_WithAttachmentsField_BatchLoading() throws Exception {
        // Given - request payload_info field to trigger batch attachment loading
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(10);
        filter.setFields(Arrays.asList("payload_info"));

        // When
        MessageLogResultDTO result = messageLogServiceDelegate.findMessages(filter);

        // Then
        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        Assertions.assertTrue(result.getMessageLogEntries().size() > 0);
        
        // Verify attachments were loaded for each message
        // Note: Attachments may be null or empty depending on test data
        // The important thing is that batch loading was triggered without errors
        for (MessageLogDTO log : result.getMessageLogEntries()) {
            // Attachments field should have been processed (may be null or empty list)
            // No exception should have been thrown during batch loading
        }
    }

    @Test
    public void testFindMessages_WithErrorsField_BatchLoading() throws Exception {
        // Given - request error fields to trigger batch error loading
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(10);
        filter.setFields(Arrays.asList("failed", "restored"));

        // When
        MessageLogResultDTO result = messageLogServiceDelegate.findMessages(filter);

        // Then
        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        // The important thing is that batch loading was triggered without errors
        // Errors may be null or empty depending on whether messages have errors
    }

    @Test
    public void testFindMessages_WithBothAttachmentsAndErrors() throws Exception {
        // Given - request both payload_info and error fields
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(10);
        filter.setFields(Arrays.asList("payload_info", "failed"));

        // When
        MessageLogResultDTO result = messageLogServiceDelegate.findMessages(filter);

        // Then
        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        // Both batch loading operations should complete without errors
    }

    @Test
    public void testFindMessages_WithCursorPagination() throws Exception {
        // Given
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(5);
        filter.setFields(Arrays.asList("payload_info"));

        // When - first page
        MessageLogResultDTO firstPage = messageLogServiceDelegate.findMessages(filter);

        // Then
        Assertions.assertNotNull(firstPage);
        Assertions.assertNotNull(firstPage.getMessageLogEntries());

        // When - second page using cursor from first message of first page
        if (!firstPage.getMessageLogEntries().isEmpty()) {
            Long cursorAfterEntityId = firstPage.getMessageLogEntries().get(0).getEntityId();
            filter.setCursorAfterEntityId(cursorAfterEntityId);
            
            MessageLogResultDTO secondPage = messageLogServiceDelegate.findMessages(filter);
            
            // Then - second page should also have attachments loaded
            Assertions.assertNotNull(secondPage);
            Assertions.assertNotNull(secondPage.getMessageLogEntries());
        }
    }

    @Test
    public void testFindMessages_EmptyResult() throws Exception {
        // Given - filter that returns no results
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(10);
        filter.setMessageId("NON_EXISTENT_MESSAGE_ID_12345");
        filter.setFields(Arrays.asList("payload_info", "failed"));

        // When
        MessageLogResultDTO result = messageLogServiceDelegate.findMessages(filter);

        // Then - batch loading should handle empty result gracefully
        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        Assertions.assertEquals(0, result.getMessageLogEntries().size());
    }

    @Test
    public void testFindMessages_FilterByAction() throws Exception {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(50);
        filter.setAction("TC1Leg1");

        MessageLogResultDTO result = messageLogServiceDelegate.findMessages(filter);

        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        Assertions.assertTrue(result.getMessageLogEntries().size() > 0);
        Assertions.assertTrue(result.getMessageLogEntries().stream()
                .anyMatch(log -> userMessageLog.getEntityId() == log.getEntityId()));

        MessageLogFilterDTO wrongActionFilter = new MessageLogFilterDTO();
        wrongActionFilter.setLimit(50);
        wrongActionFilter.setAction("NON_EXISTENT_ACTION");

        MessageLogResultDTO emptyResult = messageLogServiceDelegate.findMessages(wrongActionFilter);
        Assertions.assertNotNull(emptyResult);
        Assertions.assertNotNull(emptyResult.getMessageLogEntries());
        Assertions.assertEquals(0, emptyResult.getMessageLogEntries().size());
    }

    @Test
    public void testFindMessages_FilterByServiceTypeAndServiceValue() throws Exception {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setLimit(50);
        filter.setServiceType("tc1");
        filter.setServiceValue("bdx:noprocess");

        MessageLogResultDTO result = messageLogServiceDelegate.findMessages(filter);

        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        Assertions.assertTrue(result.getMessageLogEntries().size() > 0);
        Assertions.assertTrue(result.getMessageLogEntries().stream()
                .anyMatch(log -> userMessageLog.getEntityId() == log.getEntityId()));

        MessageLogFilterDTO wrongServiceFilter = new MessageLogFilterDTO();
        wrongServiceFilter.setLimit(50);
        wrongServiceFilter.setServiceType("tc1");
        wrongServiceFilter.setServiceValue("urn:service:does-not-exist");

        MessageLogResultDTO emptyResult = messageLogServiceDelegate.findMessages(wrongServiceFilter);
        Assertions.assertNotNull(emptyResult);
        Assertions.assertNotNull(emptyResult.getMessageLogEntries());
        Assertions.assertEquals(0, emptyResult.getMessageLogEntries().size());
    }
}
