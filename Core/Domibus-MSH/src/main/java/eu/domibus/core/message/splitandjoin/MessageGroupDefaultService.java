package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class MessageGroupDefaultService implements MessageGroupService {

    public static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageGroupDefaultService.class);

    @Autowired
    protected MessageGroupDao messageGroupDao;

    @Autowired
    protected UserMessageDao userMessageDao;

    @Autowired
    protected UserMessageService userMessageService;

    @Transactional(propagation = Propagation.REQUIRED)
    @Override
    public void setSourceMessageId(String sourceMessageId, String groupId) {
        LOG.debug("Updating the SourceMessage id [{}] for group [{}]", sourceMessageId, groupId);
        final MessageGroupEntity messageGroupEntity = messageGroupDao.findByGroupId(groupId);
        final UserMessage sourceMessage = userMessageDao.findByMessageId(sourceMessageId, MSHRole.RECEIVING);
        messageGroupEntity.setSourceMessage(sourceMessage);
        messageGroupDao.update(messageGroupEntity);
    }

    @Override
    @Retryable(retryFor = {ObjectOptimisticLockingFailureException.class}, maxAttempts = 3)
    public synchronized void incrementSentFragments(String groupId) {
        LOG.debug("Incrementing the sentFragments count for group [{}]", groupId);

        final MessageGroupEntity groupEntity = messageGroupDao.incrementSentFragments(groupId);

        LOG.debug("Sent fragments [{}] out of [{}] for group [{}]", groupEntity.getSentFragments(), groupEntity.getFragmentCount(), groupId);
    }

    @Override
    @Retryable(retryFor = {ObjectOptimisticLockingFailureException.class}, maxAttempts = 3)
    public synchronized void incrementReceivedFragments(String groupId, String backendName) {
        LOG.debug("Incrementing receivedFragments count for group [{}]", groupId);

        final MessageGroupEntity groupEntity = messageGroupDao.incrementReceivedFragments(groupId);

        LOG.debug("Received fragments [{}] out of expected [{}] for group [{}]", groupEntity.getReceivedFragments(), groupEntity.getFragmentCount(), groupEntity.getGroupId());

        if (groupEntity.getReceivedFragments().equals(groupEntity.getFragmentCount())) {
            LOG.info("All fragment files received for group [{}], scheduling the source message rejoin", groupEntity.getGroupId());

            userMessageService.scheduleSourceMessageRejoinFile(groupEntity.getGroupId(), backendName);
        }
    }

    @Override
    public String findGroupIdByFragmentUserMessage(UserMessage fragmentUserMessage) {
        if (fragmentUserMessage == null) {
            return null;
        }
        return messageGroupDao.findGroupIdByUserMessageEntityId(fragmentUserMessage.getEntityId());
    }
}
