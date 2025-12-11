package eu.domibus.core.message;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.MessagesLogService;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.MessageType;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.converter.MessageCoreMapper;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.web.rest.ro.MessageLogRO;
import eu.domibus.web.rest.ro.MessageLogResultRO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Federico Martini
 * @author Ion Perpegel
 * @since 3.2
 */
@Service
public class MessagesLogServiceImpl implements MessagesLogService, MessagesLogInternalService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessagesLogServiceImpl.class);

    private final Set<MessageStatus> hasNoEnvelopes = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            MessageStatus.SEND_FAILURE,
            MessageStatus.WAITING_FOR_RETRY,
            MessageStatus.SEND_ENQUEUED,
            MessageStatus.READY_TO_PULL
    )));

    private final UserMessageLogDao userMessageLogDao;

    private final SignalMessageLogDao signalMessageLogDao;

    private final MessageCoreMapper messageCoreConverter;

    private final MessagesLogServiceHelper messagesLogServiceHelper;

    private final MessageLogDictionaryDataService messageLogDictionaryDataService;

    public MessagesLogServiceImpl(UserMessageLogDao userMessageLogDao, SignalMessageLogDao signalMessageLogDao,
                                  MessageCoreMapper messageCoreConverter, MessagesLogServiceHelper messagesLogServiceHelper,
                                  MessageLogDictionaryDataService messageLogDictionaryDataService) {
        this.userMessageLogDao = userMessageLogDao;
        this.signalMessageLogDao = signalMessageLogDao;
        this.messageCoreConverter = messageCoreConverter;

        this.messagesLogServiceHelper = messagesLogServiceHelper;
        this.messageLogDictionaryDataService = messageLogDictionaryDataService;
    }

    @Override
    @Transactional(readOnly = true)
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
    @Transactional
    public List<MessageLogInfo> findAllInfoCSV(MessageType messageType, int max, String orderByColumn, boolean asc, Map<String, Object> filters, List<String> fields) {
        MessageLogDao dao = getMessageLogDao(messageType);
        List<MessageLogInfo> resultList = dao.findAllInfoPaged(0, max, orderByColumn, asc, filters, fields);
        resultList.forEach(msgInfo -> {
            messageLogDictionaryDataService.addDictionaryData(fields, msgInfo);
        });
        return resultList;
    }

    /**
     * {@inheritDoc}
    * @deprecated Use {@link #findMessages(MessageType, Long, int, Map, List)} with entityId cursor instead
     */
    @Override
    @Deprecated
    @Transactional(readOnly = true)
    public List<MessageLogInfo> findMessages(MessageType messageType, String cursor, int pageSize, Map<String, Object> filters, List<String> fields) {
        LOG.debug("Finding messages for API - messageType: {}, cursor (messageId): {}, pageSize: {}", messageType, cursor, pageSize);
        
        // Add cursor to filters for pagination
        Map<String, Object> apiFilters = new HashMap<>(filters != null ? filters : Collections.emptyMap());
        if (cursor != null && !cursor.isEmpty()) {
            apiFilters.put("minMessageId", cursor);
        }
        
        // Get appropriate DAO and query messages
        MessageLogDao dao = getMessageLogDao(messageType);
        List<MessageLogInfo> resultList = dao.findAllInfoPaged(0, pageSize, "messageId", true, apiFilters, fields);
        
        // Add dictionary data for each message
        resultList.forEach(msgInfo -> {
            messageLogDictionaryDataService.addDictionaryData(fields, msgInfo);
        });
        
        LOG.debug("Found {} messages for API", resultList.size());
        return resultList;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<MessageLogInfo> findMessages(MessageType messageType, Long cursorEntityId, int pageSize, Map<String, Object> filters, List<String> fields) {
        LOG.debug("Finding messages for API - messageType: {}, cursorEntityId: {}, pageSize: {}", messageType, cursorEntityId, pageSize);
        
        // Add cursor to filters for pagination using cursorEntityId (strict > operator)
        Map<String, Object> apiFilters = new HashMap<>(filters != null ? filters : Collections.emptyMap());
        if (cursorEntityId != null) {
            apiFilters.put(MessageLogInfoFilter.CURSOR_ENTITY_ID, cursorEntityId);
        }
        
        // Get appropriate DAO and query messages ordered by entityId
        MessageLogDao dao = getMessageLogDao(messageType);
        List<MessageLogInfo> resultList = dao.findAllInfoPaged(0, pageSize, "entityId", true, apiFilters, fields);
        
        // Add dictionary data for each message
        resultList.forEach(msgInfo -> {
            messageLogDictionaryDataService.addDictionaryData(fields, msgInfo);
        });
        
        LOG.debug("Found {} messages for API", resultList.size());
        return resultList;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<MessageLogInfo> findMessagesBefore(MessageType messageType, Long cursorBeforeEntityId, int pageSize, Map<String, Object> filters, List<String> fields) {
        LOG.debug("Finding messages before for API - messageType: {}, cursorBeforeEntityId: {}, pageSize: {}", messageType, cursorBeforeEntityId, pageSize);
        
        // Add cursor to filters for backward pagination using maxEntityId (strict < operator via MAX_ENTITY_ID)
        Map<String, Object> apiFilters = new HashMap<>(filters != null ? filters : Collections.emptyMap());
        if (cursorBeforeEntityId != null) {
            // Use a custom filter key for strict less than
            apiFilters.put("cursorBeforeEntityId", cursorBeforeEntityId);
        }
        
        // Get appropriate DAO and query messages ordered by entityId descending (for backward pagination)
        MessageLogDao dao = getMessageLogDao(messageType);
        List<MessageLogInfo> resultList = dao.findAllInfoPaged(0, pageSize, "entityId", false, apiFilters, fields);
        
        // Add dictionary data for each message
        resultList.forEach(msgInfo -> {
            messageLogDictionaryDataService.addDictionaryData(fields, msgInfo);
        });
        
        LOG.debug("Found {} messages before for API", resultList.size());
        return resultList;
    }

    protected List<MessageLogInfo> countAndFilter(MessageLogDao dao, int from, int max, String column, boolean asc, Map<String, Object> filters,
                                                  List<String> fields, MessageLogResultRO result) {
        List<MessageLogInfo> resultList = new ArrayList<>();
        long number = messagesLogServiceHelper.calculateNumberOfMessages(dao, filters, result);
        if (number > 0) {
            resultList = dao.findAllInfoPaged(from, max, column, asc, filters, fields);

            resultList.forEach(msgInfo -> {
                messageLogDictionaryDataService.addDictionaryData(msgInfo);
            });
        }

        return resultList;
    }

    protected void setCanDownloadMessageAndEnvelope(List<MessageLogRO> resultList) {
        LOG.debug("Check whether the message's can download or not.");
        for (MessageLogRO messageLogRO : resultList) {
            setCanDownloadMessage(messageLogRO);
            setCanDownloadEnvelope(messageLogRO);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public MessageLogInfo getMessageByEntityId(Long messageEntityId, List<String> fields) {
        LOG.debug("Getting message by entityId [{}] with fields [{}]", messageEntityId, fields);
        
        // Use findAllInfoPaged with entityId filter to get MessageLogInfo directly from query
        Map<String, Object> filters = new HashMap<>();
        filters.put("entityId", messageEntityId);
        
        // Ensure fields is not null - use empty list if null
        List<String> safeFields = fields != null ? fields : Collections.emptyList();
        
        List<MessageLogInfo> results = userMessageLogDao.findAllInfoPaged(0, 1, "entityId", true, filters, safeFields);
        
        if (results.isEmpty()) {
            LOG.debug("No message found for entityId [{}]", messageEntityId);
            return null;
        }
        
        MessageLogInfo messageLogInfo = results.get(0);
        messageLogDictionaryDataService.addDictionaryData(safeFields, messageLogInfo);
        
        return messageLogInfo;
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
