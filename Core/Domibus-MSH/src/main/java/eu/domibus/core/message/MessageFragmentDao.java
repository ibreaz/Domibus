package eu.domibus.core.message;

import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLogDto;
import eu.domibus.api.model.splitandjoin.MessageFragmentEntity;
import eu.domibus.core.dao.BasicDao;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 5.0
 */
@Repository
public class MessageFragmentDao extends BasicDao<MessageFragmentEntity> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageFragmentDao.class);

    public MessageFragmentDao() {
        super(MessageFragmentEntity.class);
    }

    @Override
    public void create(MessageFragmentEntity messageFragmentEntity) {
        UserMessage attachedUserMessage = em.find(UserMessage.class, messageFragmentEntity.getUserMessage().getEntityId());
        messageFragmentEntity.setUserMessage(attachedUserMessage);
        super.create(messageFragmentEntity);
    }

    @Timer(clazz = MessageFragmentDao.class, value = "deleteFragments")
    @Counter(clazz = MessageFragmentDao.class, value = "deleteFragments")
    public int deleteFragments(List<Long> messageIds) {
        if (CollectionUtils.isEmpty(messageIds)) {
            LOG.debug("No message fragments to delete: messageIds is empty");
            return 0;
        }
        LOG.debug("deleteFragments [{}]", messageIds.size());
        final Query deleteQuery = em.createNamedQuery("MessageFragmentEntity.deleteByMessageIds");
        deleteQuery.setParameter("IDS", messageIds);
        int result = deleteQuery.executeUpdate();
        LOG.debug("deleteFragments result [{}]", result);
        return result;
    }

    @Timer(clazz = MessageFragmentDao.class, value = "deleteFragmentsByGroupIds")
    @Counter(clazz = MessageFragmentDao.class, value = "deleteFragmentsByGroupIds")
    public int deleteFragmentsByGroupIds(List<Long> groupIds) {
        if (CollectionUtils.isEmpty(groupIds)) {
            LOG.debug("No message fragments to delete: groupIds is empty");
            return 0;
        }
        LOG.debug("deleteFragmentsByGroupIds [{}]", groupIds.size());
        final Query deleteQuery = em.createNamedQuery("MessageFragmentEntity.deleteByGroupIds");
        deleteQuery.setParameter("GROUP_IDS", groupIds);
        int result = deleteQuery.executeUpdate();
        LOG.debug("deleteFragmentsByGroupIds result [{}]", result);
        return result;
    }

    public List<UserMessageLogDto> findUserMessageLogsBySourceMessageIds(List<Long> sourceMessageIds) {
        if (CollectionUtils.isEmpty(sourceMessageIds)) {
            LOG.debug("No fragment message logs to find: sourceMessageIds is empty");
            return List.of();
        }
        TypedQuery<UserMessageLogDto> query = em.createNamedQuery(
                "MessageFragmentEntity.findUserMessageLogsBySourceMessageIds", UserMessageLogDto.class);
        query.setParameter("SOURCE_MESSAGE_IDS", sourceMessageIds);
        return query.getResultList();
    }
}
