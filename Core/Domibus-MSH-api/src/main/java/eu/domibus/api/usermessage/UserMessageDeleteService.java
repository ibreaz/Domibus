package eu.domibus.api.usermessage;

import eu.domibus.api.model.MSHRole;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
public interface UserMessageDeleteService {

    @Transactional
    Runnable deleteFailedMessage(String messageId);

    @Transactional
    Runnable deleteMessageNotInFinalStatus(String messageId, MSHRole mshRole);

    @Transactional
    Runnable deleteMessageInFinalStatus(String messageId, MSHRole mshRole);

    /**
     *
     * @param messageId
     * @param mshRole
     * @return {@link Runnable} to delete Files on the file system after the end of the current transaction
     */
    Runnable deleteMessage(String messageId, MSHRole mshRole);

    List<String> deleteMessagesInFinalStatusDuringPeriod(Long start, Long end, String originalUser);

    @Transactional
    void deleteMessagesWithIDs(List<Long> ids);
}
