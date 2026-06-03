package eu.domibus.core.message.dictionary;

import eu.domibus.api.model.*;
import eu.domibus.core.message.MessageStatusDao;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;

/**
 * @author Cosmin Baciu
 * @since 5.0.3
 */
@Service
public class StaticDictionaryServiceHelper {

    protected MessageStatusDao messageStatusDao;
    protected NotificationStatusDao notificationStatusDao;
    protected MshRoleDao mshRoleDao;

    public StaticDictionaryServiceHelper(MessageStatusDao messageStatusDao, NotificationStatusDao notificationStatusDao, MshRoleDao mshRoleDao) {
        this.messageStatusDao = messageStatusDao;
        this.notificationStatusDao = notificationStatusDao;
        this.mshRoleDao = mshRoleDao;
    }

    @Transactional
    public void createEntries() {
        Arrays.stream(MessageStatus.values()).forEach(messageStatus -> findOrCreate(messageStatus));
        Arrays.stream(NotificationStatus.values()).forEach(notificationStatus -> findOrCreate(notificationStatus));
        Arrays.stream(MSHRole.values()).forEach(mshRole -> findOrCreate(mshRole));
    }

    public MessageStatusEntity findOrCreate(final MessageStatus messageStatus) {
        if (messageStatus == null) {
            return null;
        }

        MessageStatusEntity mshRoleEntity = messageStatusDao.findByValue(messageStatus);
        if (mshRoleEntity != null) {
            return mshRoleEntity;
        }
        MessageStatusEntity entity = new MessageStatusEntity();
        entity.setMessageStatus(messageStatus);
        messageStatusDao.create(entity);
        return entity;
    }

    public NotificationStatusEntity findOrCreate(final NotificationStatus notificationStatus) {
        if (notificationStatus == null) {
            return null;
        }

        NotificationStatusEntity mshRoleEntity = notificationStatusDao.findByValue(notificationStatus);
        if (mshRoleEntity != null) {
            return mshRoleEntity;
        }
        NotificationStatusEntity entity = new NotificationStatusEntity();
        entity.setStatus(notificationStatus);
        notificationStatusDao.create(entity);
        return entity;
    }
    public MSHRoleEntity findOrCreate(final MSHRole role) {
        if (role == null) {
            return null;
        }

        MSHRoleEntity mshRoleEntity = mshRoleDao.findByValue(role);
        if (mshRoleEntity != null) {
            return mshRoleEntity;
        }
        MSHRoleEntity entity = new MSHRoleEntity();
        entity.setRole(role);
        mshRoleDao.create(entity);
        return entity;
    }
}