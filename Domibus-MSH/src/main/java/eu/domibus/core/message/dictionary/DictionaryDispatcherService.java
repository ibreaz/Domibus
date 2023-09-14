package eu.domibus.core.message.dictionary;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.NotificationStatus;
import eu.domibus.core.dao.DictionaryDao;
import eu.domibus.core.message.MessageStatusDao;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import static eu.domibus.core.message.MessageLogInfoFilter.*;
import static eu.domibus.web.rest.MessageLogResource.*;

@Service
public class DictionaryDispatcherService {

    @Autowired
    private MessageStatusDao messageStatusDao;

    @Autowired
    private MshRoleDao mshRoleDao;

    @Autowired
    private NotificationStatusDao notificationStatusDao;

    @Autowired
    private ActionDao actionDao;

    @Autowired
    ServiceDao serviceDao;

//    public DictionaryDao getDao(Class type) {
//        if (type == MessageStatus.class) {
//            return messageStatusDao;
//        }
//        if (type == MSHRole.class) {
//            return mshRoleDao;
//        }
//        if (type == NotificationStatus.class) {
//            return notificationStatusDao;
//        }
//
//        throw new TypeNotPresentException(type.getTypeName(), null);
//    }

    public DictionaryDao getDao(String type) {
        switch (type) {
            case PROPERTY_MESSAGE_STATUS:
                return messageStatusDao;
            case PROPERTY_MSH_ROLE:
                return mshRoleDao;
            case PROPERTY_NOTIFICATION_STATUS:
                return notificationStatusDao;
            case MESSAGE_ACTION:
                return actionDao;
//            case MESSAGE_SERVICE_TYPE:
//                return serviceDao;
//            case MESSAGE_SERVICE_VALUE:
//                return serviceDao;
            default:
                throw new RuntimeException("");
        }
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
