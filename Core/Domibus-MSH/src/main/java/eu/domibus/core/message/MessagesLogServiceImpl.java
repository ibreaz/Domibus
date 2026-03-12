package eu.domibus.core.message;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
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
    @Transactional(readOnly = true)
    public List<Long> findMessageEntityIds(MessageType messageType, Map<String, Object> filters, int maxResults) {
        MessageLogDao dao = getMessageLogDao(messageType);
        return dao.findMessageEntityIdsPaged(filters, maxResults);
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
     */
    @Override
    @Transactional(readOnly = true)
    public List<MessageLogInfo> findMessages(MessageType messageType, Long cursorAfterEntityId, int pageSize, Map<String, Object> filters, List<String> fields, String orderBy, Boolean ascending) {
        return findMessagesWithCursor(messageType, cursorAfterEntityId, true, pageSize, filters, fields, orderBy, ascending);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<MessageLogInfo> findMessagesBefore(MessageType messageType, Long cursorBeforeEntityId, int pageSize, Map<String, Object> filters, List<String> fields, String orderBy, Boolean ascending) {
        return findMessagesWithCursor(messageType, cursorBeforeEntityId, false, pageSize, filters, fields, orderBy, ascending);
    }

    /**
     * Common method for cursor-based pagination in both forward and backward directions.
     * 
     * @param messageType The type of message (USER_MESSAGE or SIGNAL_MESSAGE)
     * @param cursorAfterEntityId The cursor entityId for pagination (null for first page)
     * @param isForward true for forward pagination (>), false for backward pagination (<)
     * @param pageSize Maximum number of messages to return
     * @param filters Additional filters to apply
     * @param fields Fields to include in the result
     * @param orderBy Column to order by (default: entityId)
    * @param ascending Sort order (default: true for forward, false for backward).
    *                  When a cursor is provided, the sort direction must match the cursor direction:
    *                  forward cursor requires ascending=true, backward cursor requires ascending=false.
     * @return List of MessageLogInfo matching the criteria
     */
    private List<MessageLogInfo> findMessagesWithCursor(
            MessageType messageType,
            Long cursorAfterEntityId,
            boolean isForward,
            int pageSize,
            Map<String, Object> filters,
            List<String> fields,
            String orderBy,
            Boolean ascending) {
        
        LOG.debug("Finding messages {} cursor - messageType: {}, cursor: {}, pageSize: {}, orderBy: {}, ascending: {}",
                isForward ? "after" : "before", messageType, cursorAfterEntityId, pageSize, orderBy, ascending);
        
        // Add cursor to filters for pagination
        Map<String, Object> apiFilters = new HashMap<>(filters != null ? filters : Collections.emptyMap());
        if (cursorAfterEntityId != null) {
            String cursorKey = isForward ? MessageLogInfoFilter.CURSOR_AFTER_ENTITY_ID : MessageLogInfoFilter.CURSOR_BEFORE_ENTITY_ID;
            apiFilters.put(cursorKey, cursorAfterEntityId);
        }
        
        // Use provided orderBy and ascending, or default based on a direction
        String sortColumn = (orderBy != null && !orderBy.isEmpty()) ? orderBy : "entityId";
        boolean sortAsc = (ascending != null) ? ascending : isForward; // forward=asc, backward=desc

        if (cursorAfterEntityId != null && sortAsc != isForward) {
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_007, String.format(
                "Invalid pagination parameters: cursor direction [%s] requires ascending [%s], but received [%s]",
                isForward ? "forward" : "backward",
                isForward,
                sortAsc
            ));
        }
        
        // Get appropriate DAO and query messages
        MessageLogDao dao = getMessageLogDao(messageType);
        List<MessageLogInfo> resultList = dao.findAllInfoPaged(0, pageSize, sortColumn, sortAsc, apiFilters, fields);
        
        // Add dictionary data for each message
        resultList.forEach(msgInfo -> {
            messageLogDictionaryDataService.addDictionaryData(fields, msgInfo);
        });
        
        LOG.debug("Found {} messages", resultList.size());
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
