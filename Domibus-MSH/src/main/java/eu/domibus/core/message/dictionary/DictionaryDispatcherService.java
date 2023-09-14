package eu.domibus.core.message.dictionary;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.NotificationStatus;
import eu.domibus.core.dao.DictionaryDao;
import eu.domibus.core.message.MessageStatusDao;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DictionaryDispatcherService {

    @Autowired
    protected MessageStatusDao messageStatusDao;

    @Autowired
    private MshRoleDao mshRoleDao;

    @Autowired
    NotificationStatusDao notificationStatusDao;

    public DictionaryDao getDao(Class type) {
        if (type == MessageStatus.class) {
            return messageStatusDao;
        }
        if (type == MSHRole.class) {
            return mshRoleDao;
        }
        if (type == NotificationStatus.class) {
            return notificationStatusDao;
        }

        throw new TypeNotPresentException(type.getTypeName(), null);
    }

//    public <T extends DictionaryDao> T getDaoByType(Class daoType) {
//        if (daoType == MessageStatusDao.class) {
//            return messageStatusDao;
//        }
//        if (daoType == MshRoleDao.class) {
//            return mshRoleDao;
//        }
//        return null;
//    }
}
