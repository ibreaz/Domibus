package eu.domibus.api.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link MessageStatus} enum methods.
 * Tests verify that the CREATED status is properly categorized in various state lists.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class MessageStatusTest {

    /**
     * Test that CREATED status is properly recognized as non-archivable.
     * CREATED messages are drafts that should not be archived.
     */
    @Test
    public void createdStatus_isNonArchivable() {
        List<MessageStatus> nonArchivable = MessageStatus.getNonArchivableStates();
        assertTrue(nonArchivable.contains(MessageStatus.CREATED), "CREATED should be non-archivable");
        assertTrue(nonArchivable.contains(MessageStatus.SEND_FAILURE), "SEND_FAILURE should be non-archivable");
        assertTrue(nonArchivable.contains(MessageStatus.DELETED), "DELETED should be non-archivable");
    }

    /**
     * Test that CREATED status is properly recognized as not-final.
     * CREATED is a transient state - the message is waiting for action (attachments or send request).
     */
    @Test
    public void createdStatus_isNotFinal() {
        List<MessageStatus> notFinal = MessageStatus.getNotFinalStates();
        assertTrue(notFinal.contains(MessageStatus.CREATED), "CREATED should be not-final");
        assertTrue(notFinal.contains(MessageStatus.SEND_ENQUEUED), "SEND_ENQUEUED should be not-final");
        assertTrue(notFinal.contains(MessageStatus.WAITING_FOR_RETRY), "WAITING_FOR_RETRY should be not-final");
    }

    /**
     * Test that CREATED status is NOT in successful states.
     * Only ACKNOWLEDGED, RECEIVED, DOWNLOADED are successful.
     */
    @Test
    public void createdStatus_isNotSuccessful() {
        List<MessageStatus> successful = MessageStatus.getSuccessfulStates();
        assertFalse(successful.contains(MessageStatus.CREATED), "CREATED should not be successful");
    }

    /**
     * Test that CREATED status is NOT in unsuccessful states.
     * CREATED is a draft state, not a failure. Unsuccessful states are SEND_ATTEMPT_FAILED, SEND_FAILURE, WAITING_FOR_RETRY.
     */
    @Test
    public void createdStatus_isNotUnsuccessful() {
        List<MessageStatus> unsuccessful = MessageStatus.getUnsuccessfulStates();
        assertFalse(unsuccessful.contains(MessageStatus.CREATED), "CREATED should not be unsuccessful");
    }

    /**
     * Test that CREATED status is NOT in final states for dropping partition.
     * CREATED messages are still in progress and should not trigger partition drops.
     */
    @Test
    public void createdStatus_isNotFinalForDroppingPartition() {
        List<MessageStatus> finalStates = MessageStatus.getFinalStatesForDroppingPartition();
        assertFalse(finalStates.contains(MessageStatus.CREATED), "CREATED should not be final for dropping partition");
    }
}
