package eu.domibus.core.message.dictionary;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.core.dao.BasicDao;
import eu.domibus.core.dao.SingleValueDictionaryDao;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.time.TimezoneOffsetDao;
import org.springframework.stereotype.Service;

import static eu.domibus.core.message.MessageLogInfoFilter.*;
import static eu.domibus.web.rest.MessageLogResource.*;

@Service
public class DictionaryDispatcherService {
    private final MessageStatusDao messageStatusDao;

    private final MshRoleDao mshRoleDao;

    private final NotificationStatusDao notificationStatusDao;

    private final ActionDao actionDao;

    private final ServiceDao serviceDao;

    private final PartyIdDao partyIdDao;

    private final TimezoneOffsetDao timezoneOffsetDao;

    public DictionaryDispatcherService(MessageStatusDao messageStatusDao, MshRoleDao mshRoleDao, NotificationStatusDao notificationStatusDao,
                                       ActionDao actionDao, ServiceDao serviceDao, PartyIdDao partyIdDao, TimezoneOffsetDao timezoneOffsetDao) {
        this.messageStatusDao = messageStatusDao;
        this.mshRoleDao = mshRoleDao;
        this.notificationStatusDao = notificationStatusDao;
        this.actionDao = actionDao;
        this.serviceDao = serviceDao;
        this.partyIdDao = partyIdDao;
        this.timezoneOffsetDao = timezoneOffsetDao;
    }

    public SingleValueDictionaryDao getSingleValueDao(String field) {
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

    public BasicDao getDao(String field) {
        switch (field) {
            case PROPERTY_MESSAGE_STATUS:
                return messageStatusDao;
            case PROPERTY_MSH_ROLE:
                return mshRoleDao;
            case PROPERTY_NOTIFICATION_STATUS:
                return notificationStatusDao;
            case MESSAGE_ACTION:
                return actionDao;
            case MESSAGE_SERVICE_TYPE:
            case MESSAGE_SERVICE_VALUE:
                return serviceDao;
            case PROPERTY_FROM_PARTY_ID:
            case PROPERTY_TO_PARTY_ID:
                return partyIdDao;
            case PROPERTY_NEXT_ATTEMPT_TIMEZONEID:
                return timezoneOffsetDao;
            default:
                throw new DomibusCoreException(DomibusCoreErrorCode.DOM_001, "No DAO service found for field [" + field + "]");
        }
    }
}
