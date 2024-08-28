package eu.domibus.api.usermessage;

import eu.domibus.api.model.MSHRole;

import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
public interface UserMessageDeleteService {

    Runnable deleteFailedMessage(String messageId);

    Runnable deleteMessageNotInFinalStatus(String messageId, MSHRole mshRole);

    Runnable deleteMessageInFinalStatus(String messageId, MSHRole mshRole);

    /**
     *
     * @param messageId
     * @param mshRole
     * @return {@link Runnable} to delete Files on the file system after the end of the current transaction
     */
    Runnable deleteMessage(String messageId, MSHRole mshRole);

    List<String> deleteMessagesInFinalStatusDuringPeriod(Long start, Long end, String originalUser);

    void deleteMessagesWithIDs(List<Long> ids);
}
