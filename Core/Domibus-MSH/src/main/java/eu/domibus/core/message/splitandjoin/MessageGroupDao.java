package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.MessageStatusEntity;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.core.dao.BasicDao;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.util.Collections;
import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@Repository
public class MessageGroupDao extends BasicDao<MessageGroupEntity> {


    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageGroupDao.class);

    private final MessageStatusDao messageStatusDao;

    public MessageGroupDao(MessageStatusDao messageStatusDao) {
        super(MessageGroupEntity.class);
        this.messageStatusDao = messageStatusDao;
    }

    public MessageGroupEntity findByUserMessageEntityIdWithMessageHeader(Long userMessageEntityId) {
        final TypedQuery<MessageGroupEntity> namedQuery = em.createNamedQuery("MessageGroupEntity.findByUserMessageEntityIdWithMessageHeader", MessageGroupEntity.class);
        namedQuery.setParameter("USER_MESSAGE_ENTITY_ID", userMessageEntityId);
        return DataAccessUtils.singleResult(namedQuery.getResultList());
    }

    public MessageGroupEntity findByUserMessageEntityId(Long userMessageEntityId) {
        final TypedQuery<MessageGroupEntity> namedQuery = em.createNamedQuery("MessageGroupEntity.findByUserMessageEntityId", MessageGroupEntity.class);
        namedQuery.setParameter("USER_MESSAGE_ENTITY_ID", userMessageEntityId);
        return DataAccessUtils.singleResult(namedQuery.getResultList());
    }

    public String findGroupIdByUserMessageEntityId(Long userMessageEntityId) {
        final TypedQuery<String> namedQuery = em.createNamedQuery("MessageGroupEntity.findGroupIdByUserMessageEntityId", String.class);
        namedQuery.setParameter("USER_MESSAGE_ENTITY_ID", userMessageEntityId);
        return DataAccessUtils.singleResult(namedQuery.getResultList());
    }

    public MessageGroupEntity findByGroupId(String groupId) {
        final TypedQuery<MessageGroupEntity> namedQuery = em.createNamedQuery("MessageGroupEntity.findByGroupId", MessageGroupEntity.class);
        namedQuery.setParameter("GROUP_ID", groupId);
        try {
            return DataAccessUtils.singleResult(namedQuery.getResultList());
        } catch (IncorrectResultSizeDataAccessException e) {
            LOG.error("Error while finding MessageGroupEntity by groupId [{}]: {}", groupId, e.getMessage(), e);
            throw e;
        }
    }

    @Transactional
    public MessageGroupEntity findByGroupIdWithMessageHeader(String groupId) {
        final TypedQuery<MessageGroupEntity> namedQuery = em.createNamedQuery("MessageGroupEntity.findByGroupIdWithMessageHeader", MessageGroupEntity.class);
        namedQuery.setParameter("GROUP_ID", groupId);
        return DataAccessUtils.singleResult(namedQuery.getResultList());
    }

    public List<MessageGroupEntity> findOngoingReceivedNonExpiredOrRejected() {
        TypedQuery<MessageGroupEntity> query = this.em.createNamedQuery("MessageGroupEntity.findReceivedNonExpiredOrRejected", MessageGroupEntity.class);
        query.setParameter("MSH_ROLE", MSHRole.RECEIVING);
        return query.getResultList();
    }

    public List<MessageGroupEntity> findOngoingSendNonExpiredOrRejected() {
        TypedQuery<MessageGroupEntity> query = this.em.createNamedQuery("MessageGroupEntity.findSendNonExpiredOrRejected", MessageGroupEntity.class);
        query.setParameter("MSH_ROLE", MSHRole.SENDING);

        MessageStatusEntity sendEnqueuedStatusEntity = messageStatusDao.findByValue(MessageStatus.SEND_ENQUEUED);
        MessageStatusEntity readyToPullStatusEntity = messageStatusDao.findByValue(MessageStatus.READY_TO_PULL);
        query.setParameter("SEND_ENQUEUED_STATUS_ID", sendEnqueuedStatusEntity.getEntityId());
        query.setParameter("READY_TO_PULL_STATUS_ID", readyToPullStatusEntity.getEntityId());

        return query.getResultList();
    }

    @Override
    public void create(MessageGroupEntity messageGroupEntity) {
        if (messageGroupEntity.getSourceMessage() == null) {
            UserMessage um = new UserMessage();
            um.setEntityId(UserMessage.DEFAULT_USER_MESSAGE_ID_PK);
            messageGroupEntity.setSourceMessage(um);
        }
        super.create(messageGroupEntity);
    }

    /*
     * While current callers have no active transaction, REQUIRES_NEW makes the transaction boundary explicit.
     *
     * The commit needs to happen here so that any optimistic locking exception is thrown within the caller's @Retryable scope,
     * even if an outer transaction is introduced in the future.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public MessageGroupEntity incrementReceivedFragments(String groupId) {
        final MessageGroupEntity groupEntity = findByGroupId(groupId);
        groupEntity.incrementReceivedFragments();
        update(groupEntity);
        return groupEntity;
    }

    /*
     * We need REQUIRES_NEW here to prevent joining the outer transaction so the optimistic lock exception is not deferred to the outer commit.
     *
     * The outer transaction is started in ReliabilityServiceImpl.handleReliability() with propagation=REQUIRED;
     * if incrementSentFragments joins this outer transaction, any optimistic lock exception triggered by this update here would be deferred to the outer commit,
     * and we wouldn't be able to catch and handle it with the @Retryable annotation in the calling method.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public MessageGroupEntity incrementSentFragments(String groupId) {
        final MessageGroupEntity groupEntity = findByGroupId(groupId);
        groupEntity.incrementSentFragments();
        update(groupEntity);
        return groupEntity;
    }

    public List<Long> findGroupIdsBySourceMessageIds(List<Long> sourceMessageIds) {
        if (CollectionUtils.isEmpty(sourceMessageIds)) {
            LOG.debug("No group ids to find: sourceMessageIds is empty");
            return Collections.emptyList();
        }
        LOG.debug("findGroupIdsBySourceMessageIds [{}]", sourceMessageIds.size());
        final TypedQuery<Long> query = em.createNamedQuery("MessageGroupEntity.findGroupIdsBySourceMessageIds", Long.class);
        query.setParameter("IDS", sourceMessageIds);
        List<Long> result = query.getResultList();
        LOG.debug("findGroupIdsBySourceMessageIds result [{}]", result.size());
        return result;
    }

    public List<Long> findSourceMessageIds(List<Long> messageIds) {
        if (CollectionUtils.isEmpty(messageIds)) {
            LOG.debug("No source message ids to find: messageIds is empty");
            return Collections.emptyList();
        }
        TypedQuery<Long> query = em.createNamedQuery("MessageGroupEntity.findSourceMessageIds", Long.class);
        query.setParameter("IDS", messageIds);
        return query.getResultList();
    }

    @Timer(clazz = MessageGroupDao.class, value = "deleteGroups")
    @Counter(clazz = MessageGroupDao.class, value = "deleteGroups")
    public int deleteGroups(List<Long> groupIds) {
        if (CollectionUtils.isEmpty(groupIds)) {
            LOG.debug("No message groups to delete: groupIds is empty");
            return 0;
        }
        LOG.debug("deleteGroups [{}]", groupIds.size());
        final Query deleteQuery = em.createNamedQuery("MessageGroupEntity.deleteByGroupIds");
        deleteQuery.setParameter("GROUP_IDS", groupIds);
        int result = deleteQuery.executeUpdate();
        LOG.debug("deleteGroups result [{}]", result);
        return result;
    }

    @Timer(clazz = MessageGroupDao.class, value = "deleteHeaders")
    @Counter(clazz = MessageGroupDao.class, value = "deleteHeaders")
    public int deleteHeaders(List<Long> groupIds) {
        if (CollectionUtils.isEmpty(groupIds)) {
            LOG.debug("No message headers to delete: groupIds is empty");
            return 0;
        }
        LOG.debug("deleteHeaders [{}]", groupIds.size());
        final Query deleteQuery = em.createNamedQuery("MessageHeaderEntity.deleteByGroupIds");
        deleteQuery.setParameter("GROUP_IDS", groupIds);
        int result = deleteQuery.executeUpdate();
        LOG.debug("deleteHeaders result [{}]", result);
        return result;
    }
}
