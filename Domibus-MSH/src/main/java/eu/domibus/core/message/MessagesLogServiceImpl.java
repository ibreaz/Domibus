package eu.domibus.core.message;

import eu.domibus.api.model.*;
import eu.domibus.core.converter.MessageCoreMapper;
import eu.domibus.core.message.dictionary.*;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.web.rest.ro.MessageLogRO;
import eu.domibus.web.rest.ro.MessageLogResultRO;
import org.springframework.beans.factory.annotation.Autowired;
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

    @Autowired
    ServiceDao serviceDao;

    @Autowired
    PartyIdDao partyIdDao;

    private void addDictionaryData(List<MessageLogInfo> resultList, List<String> fields) {
        resultList.forEach(msgInfo -> {
            if (fields.contains(PROPERTY_MESSAGE_STATUS)) {
                MessageStatusDao messageStatusDao = (MessageStatusDao) dictionaryDispatcherService.getDao(PROPERTY_MESSAGE_STATUS);
                MessageStatusEntity messageStatusEntity = messageStatusDao.findByReference(msgInfo.getMessageStatusId());
                msgInfo.setMessageStatus(messageStatusEntity.getMessageStatus());
            }
            if (fields.contains(PROPERTY_MSH_ROLE)) {
                MshRoleDao mshRoleDao = (MshRoleDao) dictionaryDispatcherService.getDao(PROPERTY_MSH_ROLE);
                MSHRoleEntity mshRoleEntity = mshRoleDao.findByReference(msgInfo.getMshRoleId());
                msgInfo.setMshRole(mshRoleEntity.getRole());
            }
            if (fields.contains(PROPERTY_NOTIFICATION_STATUS)) {
                NotificationStatusDao notificationStatusDao = (NotificationStatusDao) dictionaryDispatcherService.getDao(PROPERTY_NOTIFICATION_STATUS);
                NotificationStatusEntity notificationStatusEntity = notificationStatusDao.findByReference(msgInfo.getNotificationStatusId());
                msgInfo.setNotificationStatus(notificationStatusEntity.getStatus());
            }
            if (fields.contains(MESSAGE_ACTION)) {
                ActionDao actionDao = (ActionDao) dictionaryDispatcherService.getDao(MESSAGE_ACTION);
                ActionEntity actionEntity = actionDao.findByReference(msgInfo.getActionId());
                msgInfo.setAction(actionEntity.getValue());
            }
            if (fields.contains(MESSAGE_SERVICE_TYPE) || fields.contains(MESSAGE_SERVICE_VALUE)) {
                ServiceEntity serviceEntity = serviceDao.findByReference(msgInfo.getServiceId());
                if (fields.contains(MESSAGE_SERVICE_TYPE)) {
                    msgInfo.setServiceType(serviceEntity.getType());
                }
                if (fields.contains(MESSAGE_SERVICE_VALUE)) {
                    msgInfo.setServiceValue(serviceEntity.getValue());
                }
            }
            if (fields.contains(PROPERTY_FROM_PARTY_ID)) {
                PartyId partyId = partyIdDao.findByReference(msgInfo.getFromPartyIdPk());
                msgInfo.setFromPartyId(partyId.getValue());
            }
            if (fields.contains(PROPERTY_TO_PARTY_ID)) {
                PartyId partyId = partyIdDao.findByReference(msgInfo.getToPartyIdPk());
                msgInfo.setToPartyId(partyId.getValue());
            }
        });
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
