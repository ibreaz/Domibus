package eu.domibus.core.payload;

import eu.domibus.api.message.PayloadUploadOrchestratorService;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.multitenancy.DomibusDomainException;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Implementation of an asynchronous payload download service.
 * Downloads payloads from external URLs (file:// or http://) in background threads
 * and stores them using PartInfoService.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class AsyncPayloadDownloadServiceImpl implements AsyncPayloadDownloadService {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AsyncPayloadDownloadServiceImpl.class);
    private static final int DEFAULT_MAX_IN_FLIGHT_DOWNLOADS = 100;
    private static final String PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT = "domibus.payload.async.download.maxInFlight";

    private static final String PROTOCOL_FILE = "file";
    private static final String PROTOCOL_HTTP = "http";
    private static final String PROTOCOL_HTTPS = "https";
    private static final String PROTOCOL_FTP = "ftp";

    private final PartInfoService partInfoService;
    private final DomibusTaskExecutor domibusTaskExecutor;
    private final DomainContextProvider domainContextProvider;
    private final PayloadUploadOrchestratorService payloadUploadOrchestratorService;
    private final BackendNotificationService backendNotificationService;
    private final DomibusPropertyProvider domibusPropertyProvider;
    private final UserMessageService userMessageService;
    private final UserMessageLogDao userMessageLogDao;
    private final ErrorLogService errorLogService;
    private final ExternalPayloadStreamProvider externalPayloadStreamProvider;
    private final PayloadFailureMessageSanitizer payloadFailureMessageSanitizer;
    private final ConcurrentMap<String, AtomicInteger> inFlightDownloadsByDomain;

    public AsyncPayloadDownloadServiceImpl(PartInfoService partInfoService,
                                           DomibusTaskExecutor domibusTaskExecutor,
                                           DomainContextProvider domainContextProvider,
                                           PayloadUploadOrchestratorService payloadUploadOrchestratorService,
                                           BackendNotificationService backendNotificationService,
                                           DomibusPropertyProvider domibusPropertyProvider,
                                           UserMessageService userMessageService,
                                           UserMessageLogDao userMessageLogDao,
                                           ErrorLogService errorLogService,
                                           ExternalPayloadStreamProvider externalPayloadStreamProvider,
                                           PayloadFailureMessageSanitizer payloadFailureMessageSanitizer) {
        this.partInfoService = partInfoService;
        this.domibusTaskExecutor = domibusTaskExecutor;
        this.domainContextProvider = domainContextProvider;
        this.payloadUploadOrchestratorService = payloadUploadOrchestratorService;
        this.backendNotificationService = backendNotificationService;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.userMessageService = userMessageService;
        this.userMessageLogDao = userMessageLogDao;
        this.errorLogService = errorLogService;
        this.externalPayloadStreamProvider = externalPayloadStreamProvider;
        this.payloadFailureMessageSanitizer = payloadFailureMessageSanitizer;

        this.inFlightDownloadsByDomain = new ConcurrentHashMap<>();
    }

    @Override
    public void scheduleDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType, boolean asyncNotif) {
        Domain currentDomain = domainContextProvider.getCurrentDomain();
        UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
        scheduleDownload(messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl, contentType, asyncNotif, currentDomain, userMessage, null);
    }

    private void scheduleDownload(String messageId, String contentId,
                                  Long messageEntityId, Long attachmentEntityId,
                                  String sourceUrl, String contentType, boolean asyncNotif,
                                  Domain currentDomain, UserMessage userMessage, PartInfo partInfo) {
        String domainKey = getDomainKey(currentDomain);
        int maxInFlightDownloads = getConfiguredMaxInFlightDownloads(currentDomain);
        if (!tryAcquireDownloadSlot(domainKey, maxInFlightDownloads)) {
            String errorMessage = String.format("Rejected async payload download due to capacity limit (max in-flight=%d)", maxInFlightDownloads);
            LOG.warn("{} for domain=[{}], messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}], sourceUrl=[{}]",
                    errorMessage, domainKey, messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);
            createDownloadErrorLog(messageId, messageEntityId, sourceUrl, errorMessage, userMessage);
            sendPayloadDownloadFailedEvent(messageId, contentId, messageEntityId, errorMessage, userMessage);
            return;
        }

        LOG.info("Scheduling async download for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}] from URL=[{}]",
                messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);

        partInfoService.updatePayloadProcessingState(messageEntityId, contentId, PayloadType.REFERENCE, PayloadProcessingState.IN_PROGRESS,
            "File reference download started");

        // Send PayloadSubmittedEvent with downloadStatus=STARTED
        sendPayloadDownloadStartedEvent(messageId, contentId, messageEntityId, sourceUrl, asyncNotif, userMessage, partInfo);

        // Execute download in the background using DomibusTaskExecutor to preserve domain and security context
        try {
            domibusTaskExecutor.submitLongRunningTask(
                    () -> {
                        try {
                            executeDownload(messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl, contentType, userMessage);
                        } finally {
                            releaseDownloadSlot(domainKey);
                        }
                    },
                    currentDomain,
                    null,
                    (exception) -> {
                        LOG.error("Error executing executeDownload", exception);
                    });
        } catch (Exception ex) {
            releaseDownloadSlot(domainKey);
            throw ex;
        }
    }

    private boolean tryAcquireDownloadSlot(String domainKey, int maxInFlightDownloads) {
        AtomicInteger inFlight = inFlightDownloadsByDomain.computeIfAbsent(domainKey, key -> new AtomicInteger(0));
        while (true) {
            int current = inFlight.get();
            if (current >= maxInFlightDownloads) {
                return false;
            }
            if (inFlight.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private void releaseDownloadSlot(String domainKey) {
        AtomicInteger inFlight = inFlightDownloadsByDomain.get(domainKey);
        if (inFlight == null) {
            return;
        }

        int value = inFlight.decrementAndGet();
        if (value <= 0) {
            inFlightDownloadsByDomain.remove(domainKey, inFlight);
        }
    }

    private int getConfiguredMaxInFlightDownloads(Domain domain) {
        try {
            if (domain == null) {
                Integer value = domibusPropertyProvider.getIntegerProperty(PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT);
                if (value != null && value > 0) {
                    return value;
                }
                LOG.warn("Non-positive value [{}] for property [{}], using default [{}]",
                        value, PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT, DEFAULT_MAX_IN_FLIGHT_DOWNLOADS);
                return DEFAULT_MAX_IN_FLIGHT_DOWNLOADS;
            }

            String configured = domibusPropertyProvider.getProperty(domain, PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT);
            int value = Integer.parseInt(configured);
            if (value > 0) {
                return value;
            }

            LOG.warn("Non-positive value [{}] for property [{}], using default [{}]",
                    configured, PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT, DEFAULT_MAX_IN_FLIGHT_DOWNLOADS);
            return DEFAULT_MAX_IN_FLIGHT_DOWNLOADS;
        } catch (Exception e) {
            LOG.warn("Invalid or missing value for property [{}], using default [{}]",
                    PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT, DEFAULT_MAX_IN_FLIGHT_DOWNLOADS, e);
            return DEFAULT_MAX_IN_FLIGHT_DOWNLOADS;
        }
    }

    private String getDomainKey(Domain domain) {
        if (domain == null || StringUtils.isBlank(domain.getCode())) {
            throw new DomibusDomainException("Current domain is missing or has blank code in async payload download flow");
        }
        return domain.getCode();
    }

    @Override
    public void schedulePayloadsDownload(final UserMessage userMessage, java.util.List<PartInfo> partInfos, boolean asyncNotif) {
        // This prevents a race condition where async download executes before UserMessage is committed
        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        getDomainKey(currentDomain);

        // Only register synchronization if transaction synchronization is active
//        if (TransactionSynchronizationManager.isSynchronizationActive()) {
//            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
//                @Override
//                public void afterCommit() {
//                    LOG.debug("Transaction committed, scheduling payload downloads for messageId=[{}]", messageId);
//                    scheduleExternalPayloads(messageId, messageEntityId, partInfos, asyncNotif, currentDomain);
//                }
//            });
//        } else {
//            LOG.info("No transaction synchronization active, scheduling payload downloads immediately for messageId=[{}]", messageId);
        scheduleExternalPayloads(userMessage, partInfos, asyncNotif, currentDomain);
//        }
    }

    private void scheduleExternalPayloads(UserMessage userMessage, java.util.List<PartInfo> partInfos, boolean asyncNotif,
                                          Domain currentDomain) {
        if (partInfos == null || partInfos.isEmpty()) {
            return;
        }

        java.util.List<PartInfo> externalPartInfos = partInfos.stream().filter(this::isExternalReference).toList();
        externalPartInfos.forEach(partInfo -> scheduleDownload(userMessage, asyncNotif, partInfo, currentDomain));
    }

    private void scheduleDownload(UserMessage userMessage, boolean asyncNotif, PartInfo partInfo,
                                  Domain currentDomain) {
        String messageId = userMessage.getMessageId();
        Long messageEntityId = userMessage.getEntityId();
        String sourceUrl = partInfo.getFileName();
        String contentId = partInfo.getHref();
        String mimeType = partInfo.getMime();
        Long attachmentEntityId = partInfo.getEntityId();

        LOG.info("Scheduling async download for payload: messageId=[{}], contentId=[{}], sourceUrl=[{}]",
                messageId, contentId, sourceUrl);

        try {
            scheduleDownload(
                    messageId,
                    contentId,
                    messageEntityId,
                    attachmentEntityId,
                    sourceUrl,
                    mimeType,
                    asyncNotif,
                    currentDomain,
                    userMessage,
                    partInfo
            );
        } catch (Exception e) {
            LOG.error("Failed to schedule payload download for messageId=[{}], contentId=[{}], sourceUrl=[{}]",
                    messageId, contentId, sourceUrl, e);
        }
    }

    private boolean isExternalReference(PartInfo partInfo) {
        if (!partInfoService.hasMissingContent(partInfo)) {
            return false;
        }
        String fileName = partInfo.getFileName();
        if (StringUtils.isBlank(fileName)) {
            return false;
        }
        String lowerFileName = fileName.toLowerCase();
        return lowerFileName.startsWith(PROTOCOL_FILE + "://") ||
                lowerFileName.startsWith(PROTOCOL_HTTP + "://") ||
                lowerFileName.startsWith(PROTOCOL_HTTPS + "://") ||
                lowerFileName.startsWith(PROTOCOL_FTP + "://");
    }

    /**
     * Execute the actual download operation
     */
    private void executeDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType,
                                 UserMessage userMessage) {
        try {
            LOG.debug("Starting download execution for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    messageId, contentId, messageEntityId, attachmentEntityId);

            // Use InputStream to avoid loading full content into memory (streaming)
                try (InputStream inputStream = externalPayloadStreamProvider.getDownloadInputStream(sourceUrl)) {
                // Store content and trigger scheduling using an orchestrator
                payloadUploadOrchestratorService.storePayloadAndScheduleIfReady(
                        messageEntityId,
                        contentId,
                        inputStream,
                        contentType,
                        PayloadType.REFERENCE);
            }

        } catch (Exception e) {
                String businessErrorMessage = payloadFailureMessageSanitizer.toBusinessMessage(e);
            LOG.error("Failed to download payload from URL=[{}] for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    sourceUrl, messageId, contentId, messageEntityId, attachmentEntityId, e);

                partInfoService.updatePayloadProcessingState(messageEntityId, contentId, PayloadType.REFERENCE, PayloadProcessingState.FAILED,
                    businessErrorMessage);

            String errorDetail = String.format("Failed to download attachment from URL [%s]: %s", sourceUrl, businessErrorMessage);
            createDownloadErrorLog(messageId, messageEntityId, sourceUrl, errorDetail, userMessage);

            // Send PayloadProcessedEvent with errorMessage for FAILURE case
            sendPayloadDownloadFailedEvent(messageId, contentId, messageEntityId, businessErrorMessage, userMessage);
        }
    }

    private void createDownloadErrorLog(String messageId, Long messageEntityId, String sourceUrl, String errorDetail, UserMessage userMessage) {
        // Create an error log entry where the problem occurred
        try {
            if (userMessage != null) {
                errorLogService.createErrorLog(messageId, ErrorCode.EBMS_0004, errorDetail, MSHRole.SENDING, userMessage);
                LOG.debug("Created error log entry for download failure: messageId=[{}]", messageId);
            } else {
                LOG.warn("Cannot create error log - UserMessage not found for messageEntityId=[{}], sourceUrl=[{}]", messageEntityId, sourceUrl);
            }
        } catch (Exception ex) {
            LOG.warn("Failed to create error log entry for download failure: messageId=[{}]", messageId, ex);
        }
    }

    /**
     * Send PayloadSubmittedEvent to plugins when async download starts.
     * This allows plugins to track that a download has begun.
     */
    private void sendPayloadDownloadStartedEvent(String messageId, String contentId, Long messageEntityId,
                                                 String sourceUrl, boolean asyncNotif, UserMessage userMessage, PartInfo partInfo) {
        try {
            if (userMessage == null) {
                LOG.warn("Cannot send PayloadSubmittedEvent for download start - userMessage not found: messageEntityId=[{}]", messageEntityId);
                return;
            }

            // Get PartInfo to have all payload metadata
            if (partInfo == null) {
                partInfo = partInfoService.findPartInfo(messageEntityId, contentId);
            }
            if (partInfo == null) {
                LOG.warn("Cannot send PayloadSubmittedEvent for download start - partInfo not found: contentId=[{}]", contentId);
                return;
            }

            // Get backend name from user message log
            final UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(messageEntityId);
            if (userMessageLog == null) {
                LOG.warn("Cannot send PayloadSubmittedEvent for download start - userMessageLog not found: messageEntityId=[{}]", messageEntityId);
                return;
            }
            String backendName = userMessageLog.getBackend();

            LOG.debug("Sending PayloadSubmittedEvent for async download start: messageId=[{}], contentId=[{}]",
                    messageId, contentId);

            // Send event through BackendNotificationService with REFERENCE type
            backendNotificationService.notifyPayloadSubmitted(userMessage, sourceUrl, partInfo, backendName, asyncNotif, PayloadType.REFERENCE);

        } catch (RuntimeException e) {
            LOG.warn("Failed to send PayloadSubmittedEvent for download start: messageId=[{}], contentId=[{}]",
                    messageId, contentId, e);
        }
    }

    /**
     * Send PayloadProcessedEvent to plugins when async download fails.
     * Includes errorMessage in properties to distinguish from successful processing.
     */
    private void sendPayloadDownloadFailedEvent(String messageId, String contentId, Long messageEntityId,
                                                String errorMessage, UserMessage userMessage) {
        try {
            if (userMessage == null) {
                LOG.warn("Cannot send PayloadProcessingFailedEvent for download failure - userMessage not found: messageEntityId=[{}]", messageEntityId);
                return;
            }

            // Get backend name from user message log
            final UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(messageEntityId);
            if (userMessageLog == null) {
                LOG.warn("Cannot send PayloadProcessingFailedEvent for download failure - userMessageLog not found: messageEntityId=[{}]", messageEntityId);
                return;
            }
            String backendName = userMessageLog.getBackend();

            LOG.debug("Sending PayloadProcessingFailedEvent for failed download: messageId=[{}], contentId=[{}], error=[{}]",
                    messageId, contentId, errorMessage);

            // Send new PayloadProcessingFailedEvent with REFERENCE type for download failure
            backendNotificationService.notifyPayloadProcessingFailed(
                    userMessage, contentId, errorMessage, PayloadType.REFERENCE, backendName, false);

            LOG.info("PayloadProcessingFailedEvent sent successfully for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId);

        } catch (RuntimeException e) {
            LOG.warn("Failed to send PayloadProcessingFailedEvent for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId, e);
        }
    }

}
