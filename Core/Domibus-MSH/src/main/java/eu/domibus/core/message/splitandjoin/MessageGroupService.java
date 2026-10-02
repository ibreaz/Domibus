package eu.domibus.core.message.splitandjoin;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
public interface MessageGroupService {

    void setSourceMessageId(String sourceMessageId, String groupId);

    void incrementSentFragments(String groupId);

    void incrementReceivedFragments(String groupId, String backendName);
}
