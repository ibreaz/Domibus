package eu.domibus.core.error;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.error.ErrorLogInfo;
import eu.domibus.api.error.ErrorLogInfoService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MSHRoleEntity;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.ErrorResult;
import eu.domibus.common.ErrorResultImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ERRORLOG_CLEANER_BATCH_SIZE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ERRORLOG_CLEANER_OLDER_DAYS;

/**
 * @author Thomas Dussart
 * @since 3.3
 * <p>
 * Service in charge or persisting errors.
 */
@Service
public class ErrorLogServiceImpl implements ErrorLogService, ErrorLogInfoService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ErrorLogServiceImpl.class);
    protected ErrorLogDao errorLogDao;
    protected DomibusPropertyProvider domibusPropertyProvider;
    protected MshRoleDao mshRoleDao;
    protected ErrorLogEntryTruncateUtil errorLogEntryTruncateUtil;
    protected UserMessageDao userMessageDao;

    public ErrorLogServiceImpl(ErrorLogDao errorLogDao,
                               DomibusPropertyProvider domibusPropertyProvider,
                               MshRoleDao mshRoleDao,
                               ErrorLogEntryTruncateUtil errorLogEntryTruncateUtil,
                               UserMessageDao userMessageDao) {
        this.errorLogEntryTruncateUtil = errorLogEntryTruncateUtil;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.errorLogDao = errorLogDao;
        this.mshRoleDao = mshRoleDao;
        this.userMessageDao = userMessageDao;
    }

    public void create(ErrorLogEntry errorLogEntry) {
        errorLogEntryTruncateUtil.truncate(errorLogEntry);
        if (errorLogEntry.getUserMessage() == null) {
            UserMessage um = new UserMessage();
            um.setEntityId(UserMessage.DEFAULT_USER_MESSAGE_ID_PK);
            errorLogEntry.setUserMessage(um);
        }
        errorLogDao.create(errorLogEntry);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createErrorLog(EbMS3Exception exception, MSHRole mshRole, UserMessage userMessage) {
        ErrorLogEntry errorLogEntry = new ErrorLogEntry(exception);
        MSHRoleEntity role = mshRoleDao.findByValue(mshRole);
        errorLogEntry.setMshRole(role);
        errorLogEntry.setUserMessage(userMessage);
        create(errorLogEntry);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createErrorLog(Ebms3Messaging ebms3Messaging, MSHRole mshRole, UserMessage userMessage, String userMessageInErrorId) {
        ErrorLogEntry errorLogEntry = ErrorLogEntry.parse(ebms3Messaging);
        MSHRoleEntity role = mshRoleDao.findByValue(mshRole);
        errorLogEntry.setMshRole(role);
        errorLogEntry.setUserMessage(userMessage);
        if (StringUtils.isBlank(errorLogEntry.getMessageInErrorId()) && StringUtils.isNotBlank(userMessageInErrorId)) {
            errorLogEntry.setMessageInErrorId(userMessageInErrorId); // use the id from context only if the parsed ebms message did not have a RefToMessageInError
        }
        create(errorLogEntry);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createErrorLog(String messageInErrorId, ErrorCode errorCode, String errorDetail, MSHRole mshRole, UserMessage userMessage) {
        MSHRoleEntity role = mshRoleDao.findByValue(mshRole);
        final ErrorLogEntry errorLogEntry = new ErrorLogEntry(role, messageInErrorId, errorCode.getErrorCodeName(), errorDetail);
        errorLogEntry.setUserMessage(userMessage);
        create(errorLogEntry);
    }

    @Override
    public void deleteErrorLogWithoutMessageIds() {
        int days = domibusPropertyProvider.getIntegerProperty(DOMIBUS_ERRORLOG_CLEANER_OLDER_DAYS);
        int batchSize = domibusPropertyProvider.getIntegerProperty(DOMIBUS_ERRORLOG_CLEANER_BATCH_SIZE);

        errorLogDao.deleteErrorLogsWithoutUserMessageOlderThan(days, batchSize);
    }

    @Timer(clazz = ErrorLogServiceImpl.class, value = "deleteMessages.deleteErrorLogsByMessageIdInError")
    @Counter(clazz = ErrorLogServiceImpl.class, value = "deleteMessages.deleteErrorLogsByMessageIdInError")
    @Override
    public int deleteErrorLogsByMessageIdInError(List<Long> messageEntityIds) {
        return errorLogDao.deleteErrorLogsByMessageIdInError(messageEntityIds);
    }

    @Override
    @Transactional(readOnly = true) 
    public List<ErrorLogEntry> findPaged(final int from, final int max, final String sortColumn, final boolean asc, final Map<String, Object> filters) {
        return errorLogDao.findPaged(from, max, sortColumn, asc, filters);
    }

    @Override
    @Transactional
    public List<? extends ErrorResult> getErrors(String messageId, MSHRole mshRole) {
        List<ErrorLogEntry> errorsForMessage = errorLogDao.getErrorsForMessage(messageId, mshRole);
        return errorsForMessage.stream().map(this::convert).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public List<ErrorLogEntry> getErrorsForMessage(String messageId, MSHRole role) {
        return errorLogDao.getErrorsForMessage(messageId, role);
    }

    @Override
    @Transactional
    public List<ErrorLogEntry> getErrorsForMessage(String messageId) {
        return errorLogDao.getErrorsForMessage(messageId);
    }

    public List<? extends ErrorResult> getErrorsForMessage(Long messageEntityId) {
        final List<ErrorLogEntry> errorsForMessage = errorLogDao.getErrorsForMessage(messageEntityId);
        return errorsForMessage.stream().map(this::convert).collect(Collectors.toList());
    }

    @Override
    public ErrorResultImpl convert(ErrorLogEntry errorLogEntry) {
        ErrorResultImpl result = new ErrorResultImpl();
        final String errorCodeString = errorLogEntry.getErrorCode();
        result.setErrorCodeAsString(errorCodeString);
        try {
            //we try to convert from the error code as string to a standard error code; this conversation fails(normal scenario) if this is custom error code
            final ErrorCode errorCode = ErrorCode.findBy(errorCodeString);
            result.setErrorCode(errorCode);
        } catch (IllegalArgumentException e) {
            LOG.debug("Could not convert error code string from [{}]", errorCodeString, e);
        }
        result.setErrorDetail(errorLogEntry.getErrorDetail());
        result.setMessageInErrorId(errorLogEntry.getMessageInErrorId());
        result.setMshRole(eu.domibus.common.MSHRole.valueOf(errorLogEntry.getMshRole().name()));
        result.setNotified(errorLogEntry.getNotified());
        result.setTimestamp(errorLogEntry.getTimestamp());
        result.setEntityId(errorLogEntry.getEntityId());
        result.setErrorSignalMessageId(errorLogEntry.getErrorSignalMessageId());

        return result;
    }

    // Implementation of ErrorLogInfoService (API interface for plugins)
    @Override
    public List<ErrorLogInfo> getErrorsOfMessage(Long messageEntityId) {
        final List<ErrorLogEntry> errorsForMessage = errorLogDao.getErrorsForMessage(messageEntityId);
        return errorsForMessage.stream()
                .map(this::convertToErrorLogInfo)
                .collect(Collectors.toList());
    }

    @Override
    public List<ErrorLogInfo> getAllErrorsOfMessage(Long messageEntityId) {
        final List<ErrorLogEntry> directErrors = errorLogDao.getErrorsForMessage(messageEntityId);
        final UserMessage userMessage = userMessageDao.findByEntityId(messageEntityId);
        if (userMessage == null || userMessage.getMessageId() == null) {
            return directErrors.stream()
                    .map(this::convertToErrorLogInfo)
                    .collect(Collectors.toList());
        }

        final List<ErrorLogEntry> messageInErrorEntries = errorLogDao.getErrorsForMessage(userMessage.getMessageId());

        return mergeAndPrioritizeAllErrors(directErrors, messageInErrorEntries).stream()
                .map(this::convertToErrorLogInfo)
                .collect(Collectors.toList());
    }

    @Override
    public Map<Long, List<ErrorLogInfo>> getErrorsForMessages(List<Long> messageEntityIds) {
        if (CollectionUtils.isEmpty(messageEntityIds)) {
            return Collections.emptyMap();
        }

        final List<ErrorLogEntry> allErrors = errorLogDao.getErrorsForMessages(messageEntityIds);

        return allErrors.stream()
                .collect(Collectors.groupingBy(
                        errorLogEntry -> errorLogEntry.getUserMessage().getEntityId(),
                        Collectors.mapping(
                                this::convertToErrorLogInfo,
                                Collectors.toList()
                        )
                ));
    }

    private ErrorLogInfo convertToErrorLogInfo(ErrorLogEntry entry) {
        ErrorLogInfo info = new ErrorLogInfo();
        info.setEntityId(entry.getEntityId());
        info.setErrorSignalMessageId(entry.getErrorSignalMessageId());
        info.setMessageInErrorId(entry.getMessageInErrorId());
        if (entry.getMshRole() != null) {
            info.setMshRole(entry.getMshRole());
        }
        info.setErrorCode(entry.getErrorCode());
        info.setErrorDetail(entry.getErrorDetail());
        info.setTimestamp(entry.getTimestamp());
        info.setNotified(entry.getNotified());
        return info;
    }

    private List<ErrorLogEntry> mergeAndPrioritizeAllErrors(List<ErrorLogEntry> directErrors,
                                                            List<ErrorLogEntry> messageInErrorEntries) {
        Map<Long, ErrorLogEntry> distinctById = new LinkedHashMap<>();

        for (ErrorLogEntry errorLogEntry : directErrors) {
            distinctById.put(errorLogEntry.getEntityId(), errorLogEntry);
        }
        for (ErrorLogEntry errorLogEntry : messageInErrorEntries) {
            distinctById.put(errorLogEntry.getEntityId(), errorLogEntry);
        }

        return distinctById.values().stream()
                .sorted(allErrorsComparator())
                .collect(Collectors.toList());
    }

    private Comparator<ErrorLogEntry> allErrorsComparator() {
        return Comparator
                .comparing(this::hasErrorSignalMessageId, Comparator.reverseOrder())
                .thenComparing(this::isReceivingError, Comparator.reverseOrder())
                .thenComparing(ErrorLogEntry::getTimestamp, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ErrorLogEntry::getEntityId, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private boolean hasErrorSignalMessageId(ErrorLogEntry errorLogEntry) {
        return errorLogEntry.getErrorSignalMessageId() != null;
    }

    private boolean isReceivingError(ErrorLogEntry errorLogEntry) {
        return errorLogEntry.getMshRole() == MSHRole.RECEIVING;
    }

    @Override
    @Transactional(readOnly = true) 
    public long countEntries(Map<String, Object> filters) {
        return errorLogDao.countEntries(filters);
    }

}
