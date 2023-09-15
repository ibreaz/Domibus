package eu.domibus.core.message.dictionary;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.core.dao.DictionaryDao;
import eu.domibus.core.message.MessageStatusDao;
import org.springframework.stereotype.Service;

import static eu.domibus.core.message.MessageLogInfoFilter.MESSAGE_ACTION;
import static eu.domibus.web.rest.MessageLogResource.*;

@Service
public class DictionaryDispatcherService {
    private final MessageStatusDao messageStatusDao;

    private final MshRoleDao mshRoleDao;

    private final NotificationStatusDao notificationStatusDao;

    private final ActionDao actionDao;

    public DictionaryDispatcherService(MessageStatusDao messageStatusDao, MshRoleDao mshRoleDao, NotificationStatusDao notificationStatusDao, ActionDao actionDao) {
        this.messageStatusDao = messageStatusDao;
        this.mshRoleDao = mshRoleDao;
        this.notificationStatusDao = notificationStatusDao;
        this.actionDao = actionDao;
    }

    public DictionaryDao getDao(String field) {
        switch (field) {
            case PROPERTY_MESSAGE_STATUS:
                return messageStatusDao;
            case PROPERTY_MSH_ROLE:
                return mshRoleDao;
            case PROPERTY_NOTIFICATION_STATUS:
                return notificationStatusDao;
            case MESSAGE_ACTION:
                return actionDao;
            default:
                throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "No DAO service found for field [" + field + "]");
        }
    }

}
