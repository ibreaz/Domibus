package eu.domibus.core.message;

import eu.domibus.api.model.*;
import eu.domibus.core.converter.MessageCoreMapper;
import eu.domibus.core.message.dictionary.*;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.time.TimezoneOffsetDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.web.rest.ro.MessageLogRO;
import eu.domibus.web.rest.ro.MessageLogResultRO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

import static eu.domibus.core.message.MessageLogInfoFilter.*;
import static eu.domibus.web.rest.MessageLogResource.*;

/**
 * @author Federico Martini
 * @author Ion Perpegel
 * @since 3.2
 */
@Service
public class MessagesLogServiceImpl implements MessagesLogService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessagesLogServiceImpl.class);

    private final Set<MessageStatus> hasNoEnvelopes = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            MessageStatus.SEND_FAILURE,
            MessageStatus.WAITING_FOR_RETRY,
            MessageStatus.SEND_ENQUEUED
    )));

    private final UserMessageLogDao userMessageLogDao;

    private final SignalMessageLogDao signalMessageLogDao;

    private final MessageCoreMapper messageCoreConverter;

    private final MessagesLogServiceHelper messagesLogServiceHelper;

    private final DictionaryDispatcherService dictionaryDispatcherService;

    public MessagesLogServiceImpl(UserMessageLogDao userMessageLogDao, SignalMessageLogDao signalMessageLogDao,
                                  MessageCoreMapper messageCoreConverter, MessagesLogServiceHelper messagesLogServiceHelper,
                                  DictionaryDispatcherService dictionaryDispatcherService) {
        this.userMessageLogDao = userMessageLogDao;
        this.signalMessageLogDao = signalMessageLogDao;
        this.messageCoreConverter = messageCoreConverter;

        this.messagesLogServiceHelper = messagesLogServiceHelper;
        this.dictionaryDispatcherService = dictionaryDispatcherService;
    }

    @Override
    public long countMessages(MessageType messageType, Map<String, Object> filters) {
        MessageLogDao dao = getMessageLogDao(messageType);
        return dao.countEntries(filters);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public MessageLogResultRO countAndFindPaged(MessageType messageType, int from, int max, String column, boolean asc, Map<String, Object> filters, List<String> fields) {
        MessageLogResultRO result = new MessageLogResultRO();

        MessageLogDao dao = getMessageLogDao(messageType);
        List<MessageLogInfo> resultList = countAndFilter(dao, from, max, column, asc, filters, fields, result);

        List<MessageLogRO> convertedList = resultList.stream()
                .map(messageLogInfo -> messageCoreConverter.messageLogInfoToMessageLogRO(messageLogInfo))
                .collect(Collectors.toList());

        setCanDownloadMessageAndEnvelope(convertedList);
        result.setMessageLogEntries(convertedList);

        return result;
    }

    @Override
    public List<MessageLogInfo> findAllInfoCSV(MessageType messageType, int max, String orderByColumn, boolean asc, Map<String, Object> filters) {
        MessageLogDao dao = getMessageLogDao(messageType);
        return dao.findAllInfoPaged(0, max, orderByColumn, asc, filters, Collections.emptyList());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public MessageLogRO findUserMessageById(String messageId) {
        HashMap<String, Object> filters = new HashMap<>();
        filters.put("messageId", messageId);
        MessageLogResultRO result = countAndFindPaged(MessageType.USER_MESSAGE, 0, 1, null, true, filters, Collections.emptyList());

        List<MessageLogRO> messages = result.getMessageLogEntries();
        if (messages.size() == 0) {
            LOG.info("Could not find message log entry for id [{}].", messageId);
            return null;
        }
        if (messages.size() > 1) {
            LOG.warn("Found more than one message log entry for id [{}].", messageId);
        }
        return messages.get(0);
    }

    protected List<MessageLogInfo> countAndFilter(MessageLogDao dao, int from, int max, String column, boolean asc, Map<String, Object> filters,
                                                  List<String> fields, MessageLogResultRO result) {
        List<MessageLogInfo> resultList = new ArrayList<>();
        long number = messagesLogServiceHelper.calculateNumberOfMessages(dao, filters, result);
        if (number > 0) {
            resultList = dao.findAllInfoPaged(from, max, column, asc, filters, fields);

            addDictionaryData(resultList, fields);
        }

        return resultList;
    }

    private void addDictionaryData(List<MessageLogInfo> resultList, List<String> fields) {
        resultList.forEach(msgInfo -> {
            if (fields.contains(PROPERTY_MESSAGE_STATUS)) {
                addMessageStatus(msgInfo);
            }

            if (fields.contains(PROPERTY_MSH_ROLE)) {
                addMshRole(msgInfo);
            }

            if (fields.contains(PROPERTY_NOTIFICATION_STATUS)) {
                addNotificationStatus(msgInfo);
            }

            if (fields.contains(MESSAGE_ACTION)) {
                addAction(msgInfo);
            }

            if ((fields.contains(MESSAGE_SERVICE_TYPE) || fields.contains(MESSAGE_SERVICE_VALUE))) {
                addService(fields, msgInfo);
            }

            if (fields.contains(PROPERTY_FROM_PARTY_ID)) {
                addFromParty(msgInfo);
            }

            if (fields.contains(PROPERTY_TO_PARTY_ID)) {
                addToParty(msgInfo);
            }

            addTimeZoneOffset(msgInfo);
        });
    }

    private void addTimeZoneOffset(MessageLogInfo msgInfo) {
        if (msgInfo.getNextAttemptTimezonePk() == null) {
            LOG.debug("TimezoneOffset id is null.");
            return;
        }
        TimezoneOffsetDao dao = (TimezoneOffsetDao) dictionaryDispatcherService.getDao(PROPERTY_NEXT_ATTEMPT_TIMEZONEID);
        TimezoneOffset entity = dao.findByReference(msgInfo.getNextAttemptTimezonePk());
        if (entity == null) {
            LOG.info("Could not find TimezoneOffset with id [{}]", msgInfo.getNextAttemptTimezonePk());
            return;
        }
        msgInfo.setNextAttemptTimezoneId(entity.getNextAttemptTimezoneId());
        msgInfo.setNextAttemptOffsetSeconds(entity.getNextAttemptOffsetSeconds());
    }

    private void addToParty(MessageLogInfo msgInfo) {
        if (msgInfo.getToPartyIdPk() <= 0) {
            LOG.debug("ToPartyIdPk is null");
            return;
        }
        PartyIdDao dao = (PartyIdDao) dictionaryDispatcherService.getDao(PROPERTY_TO_PARTY_ID);
        PartyId entity = dao.findByReference(msgInfo.getToPartyIdPk());
        if (entity == null) {
            LOG.info("Could not find PartyId with id [{}]", msgInfo.getToPartyIdPk());
            return;
        }
        msgInfo.setToPartyId(entity.getValue());
    }

    private void addFromParty(MessageLogInfo msgInfo) {
        if (msgInfo.getFromPartyIdPk() <= 0) {
            LOG.debug("FromPartyIdPk is null");
            return;
        }
        PartyIdDao dao = (PartyIdDao) dictionaryDispatcherService.getDao(PROPERTY_FROM_PARTY_ID);
        PartyId entity = dao.findByReference(msgInfo.getFromPartyIdPk());
        if (entity == null) {
            LOG.info("Could not find PartyId with id [{}]", msgInfo.getFromPartyIdPk());
            return;
        }
        msgInfo.setFromPartyId(entity.getValue());
    }

    private void addService(List<String> fields, MessageLogInfo msgInfo) {
        if (msgInfo.getServiceId() <= 0) {
            LOG.debug("ServiceId is null");
            return;
        }
        ServiceDao dao = (ServiceDao) dictionaryDispatcherService.getDao(MESSAGE_SERVICE_TYPE);
        ServiceEntity entity = dao.findByReference(msgInfo.getServiceId());
        if (entity == null) {
            LOG.info("Could not find ServiceEntity with id [{}]", msgInfo.getServiceId());
            return;
        }
        if (fields.contains(MESSAGE_SERVICE_TYPE)) {
            msgInfo.setServiceType(entity.getType());
        }
        if (fields.contains(MESSAGE_SERVICE_VALUE)) {
            msgInfo.setServiceValue(entity.getValue());
        }
    }

    private void addAction(MessageLogInfo msgInfo) {
        if (msgInfo.getActionId() <= 0) {
            LOG.debug("ActionId is null");
            return;
        }
        ActionDao dao = (ActionDao) dictionaryDispatcherService.getDao(MESSAGE_ACTION);
        ActionEntity entity = dao.findByReference(msgInfo.getActionId());
        if (entity == null) {
            LOG.info("Could not find ActionEntity with id [{}]", msgInfo.getActionId());
            return;
        }
        msgInfo.setAction(entity.getValue());
    }

    private void addNotificationStatus(MessageLogInfo msgInfo) {
        if (msgInfo.getNotificationStatusId() <= 0) {
            LOG.debug("NotificationStatusId is null");
            return;
        }
        NotificationStatusDao dao = (NotificationStatusDao) dictionaryDispatcherService.getDao(PROPERTY_NOTIFICATION_STATUS);
        NotificationStatusEntity entity = dao.findByReference(msgInfo.getNotificationStatusId());
        if (entity == null) {
            LOG.info("Could not find NotificationStatusEntity with id [{}]", msgInfo.getNotificationStatusId());
            return;
        }
        msgInfo.setNotificationStatus(entity.getStatus());
    }

    private void addMshRole(MessageLogInfo msgInfo) {
        if (msgInfo.getMshRoleId() <= 0) {
            LOG.debug("MshRoleId is null");
            return;
        }
        MshRoleDao dao = (MshRoleDao) dictionaryDispatcherService.getDao(PROPERTY_MSH_ROLE);
        MSHRoleEntity entity = dao.findByReference(msgInfo.getMshRoleId());
        if (entity == null) {
            LOG.info("Could not find MSHRoleEntity with id [{}]", msgInfo.getMshRoleId());
            return;
        }
        msgInfo.setMshRole(entity.getRole());
    }

    private void addMessageStatus(MessageLogInfo msgInfo) {
        if (msgInfo.getMessageStatusId() <= 0) {
            LOG.debug("MessageStatusId is null");
            return;
        }
        MessageStatusDao dao = (MessageStatusDao) dictionaryDispatcherService.getDao(PROPERTY_MESSAGE_STATUS);
        MessageStatusEntity entity = dao.findByReference(msgInfo.getMessageStatusId());
        if (entity == null) {
            LOG.info("Could not find MessageStatusEntity with id [{}]", msgInfo.getMessageStatusId());
            return;
        }
        msgInfo.setMessageStatus(entity.getMessageStatus());
    }

    protected void setCanDownloadMessageAndEnvelope(List<MessageLogRO> resultList) {
        LOG.debug("Check whether the message's can download or not.");
        for (MessageLogRO messageLogRO : resultList) {
            setCanDownloadMessage(messageLogRO);
            setCanDownloadEnvelope(messageLogRO);
        }
    }

    private void setCanDownloadMessage(MessageLogRO messageLogRO) {
        if (messageLogRO.getMessageType() == MessageType.SIGNAL_MESSAGE
                || messageLogRO.isSplitAndJoin()
                || messageLogRO.getDeleted() != null) {
            messageLogRO.setCanDownloadMessage(false);
            return;
        }

        messageLogRO.setCanDownloadMessage(true);
    }

    protected void setCanDownloadEnvelope(MessageLogRO messageLogRO) {
        MessageStatus messageStatus = messageLogRO.getMessageStatus();
        if (hasNoEnvelopes.contains(messageStatus)) {
            LOG.debug("The message [{}] status is [{}]: setting canDownloadEnvelope to false.", messageLogRO.getMessageId(), messageStatus);
            messageLogRO.setCanDownloadEnvelope(false);
            return;
        }

        messageLogRO.setCanDownloadEnvelope(true);
    }

    protected MessageLogDao getMessageLogDao(MessageType messageType) {
        return (messageType == MessageType.SIGNAL_MESSAGE) ? signalMessageLogDao : userMessageLogDao;
    }
}
