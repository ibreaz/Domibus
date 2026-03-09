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
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.annotation.PreDestroy;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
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
    private static final String NULL_DOMAIN_KEY = "_NO_DOMAIN_";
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
    private final CloseableHttpClient httpClient;
    private final ConcurrentMap<String, AtomicInteger> inFlightDownloadsByDomain;

    public AsyncPayloadDownloadServiceImpl(PartInfoService partInfoService,
                                           DomibusTaskExecutor domibusTaskExecutor,
                                           DomainContextProvider domainContextProvider,
                                           PayloadUploadOrchestratorService payloadUploadOrchestratorService,
                                           BackendNotificationService backendNotificationService,
                                           DomibusPropertyProvider domibusPropertyProvider,
                                           UserMessageService userMessageService,
                                           UserMessageLogDao userMessageLogDao,
                                           ErrorLogService errorLogService) {
        this.partInfoService = partInfoService;
        this.domibusTaskExecutor = domibusTaskExecutor;
        this.domainContextProvider = domainContextProvider;
        this.payloadUploadOrchestratorService = payloadUploadOrchestratorService;
        this.backendNotificationService = backendNotificationService;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.userMessageService = userMessageService;
        this.userMessageLogDao = userMessageLogDao;
        this.errorLogService = errorLogService;

        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectTimeout(30000)
                .setSocketTimeout(60000)
                .setConnectionRequestTimeout(10000)
                .build();

        this.httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build();

        this.inFlightDownloadsByDomain = new ConcurrentHashMap<>();
    }

    @PreDestroy
    void closeHttpClient() {
        try {
            httpClient.close();
        } catch (IOException e) {
            LOG.warn("Error closing shared HTTP client", e);
        }
    }

    @Override
    public void scheduleDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType, boolean asyncNotif) {
        Domain currentDomain = domainContextProvider.getCurrentDomain();
        scheduleDownload(messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl, contentType, asyncNotif, currentDomain);
    }

    private void scheduleDownload(String messageId, String contentId,
                                  Long messageEntityId, Long attachmentEntityId,
                                  String sourceUrl, String contentType, boolean asyncNotif,
                                  Domain currentDomain) {
        int maxInFlightDownloads = getConfiguredMaxInFlightDownloads(currentDomain);
        String domainKey = getDomainKey(currentDomain);
        if (!tryAcquireDownloadSlot(domainKey, maxInFlightDownloads)) {
            String errorMessage = String.format("Rejected async payload download due to capacity limit (max in-flight=%d)", maxInFlightDownloads);
            LOG.warn("{} for domain=[{}], messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}], sourceUrl=[{}]",
                    errorMessage, domainKey, messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);
            createDownloadErrorLog(messageId, messageEntityId, sourceUrl, errorMessage);
            sendPayloadDownloadFailedEvent(messageId, contentId, messageEntityId, sourceUrl, errorMessage);
            return;
        }

        LOG.info("Scheduling async download for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}] from URL=[{}]",
                messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);

        // Send PayloadSubmittedEvent with downloadStatus=STARTED
        sendPayloadDownloadStartedEvent(messageId, contentId, messageEntityId, sourceUrl, asyncNotif);

        // Execute download in the background using DomibusTaskExecutor to preserve domain and security context
        try {
            domibusTaskExecutor.submitLongRunningTask(
                    () -> {
                        try {
                            executeDownload(messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl, contentType);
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
        String configured = null;
        try {
            configured = domain != null
                    ? domibusPropertyProvider.getProperty(domain, PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT)
                    : domibusPropertyProvider.getProperty(PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT);
        } catch (Exception e) {
            LOG.warn("Could not read property [{}], using default [{}]", PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT, DEFAULT_MAX_IN_FLIGHT_DOWNLOADS, e);
            return DEFAULT_MAX_IN_FLIGHT_DOWNLOADS;
        }

        try {
            int value = Integer.parseInt(configured);
            if (value > 0) {
                return value;
            }
        } catch (Exception e) {
            LOG.warn("Invalid value [{}] for property [{}], using default [{}]",
                configured, PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT, DEFAULT_MAX_IN_FLIGHT_DOWNLOADS);
            return DEFAULT_MAX_IN_FLIGHT_DOWNLOADS;
        }

        LOG.warn("Non-positive value [{}] for property [{}], using default [{}]",
            configured, PROPERTY_ASYNC_DOWNLOAD_MAX_IN_FLIGHT, DEFAULT_MAX_IN_FLIGHT_DOWNLOADS);
        return DEFAULT_MAX_IN_FLIGHT_DOWNLOADS;
    }

    private String getDomainKey(Domain domain) {
        if (domain == null || StringUtils.isBlank(domain.getCode())) {
            return NULL_DOMAIN_KEY;
        }
        return domain.getCode();
    }

    @Override
    public void schedulePayloadsDownload(final UserMessage userMessage, java.util.List<PartInfo> partInfos, boolean asyncNotif) {
        // This prevents a race condition where async download executes before UserMessage is committed
        final String messageId = userMessage.getMessageId();
        final Long messageEntityId = userMessage.getEntityId();
        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        // Only register synchronization if transaction synchronization is active
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    LOG.debug("Transaction committed, scheduling payload downloads for messageId=[{}]", messageId);
                    scheduleExternalPayloads(messageId, messageEntityId, partInfos, asyncNotif, currentDomain);
                }
            });
        } else {
            LOG.info("No transaction synchronization active, scheduling payload downloads immediately for messageId=[{}]", messageId);
            scheduleExternalPayloads(messageId, messageEntityId, partInfos, asyncNotif, currentDomain);
        }
    }

    private void scheduleExternalPayloads(String messageId, Long messageEntityId, java.util.List<PartInfo> partInfos, boolean asyncNotif,
                                          Domain currentDomain) {
        if (partInfos == null || partInfos.isEmpty()) {
            return;
        }

        java.util.List<PartInfo> externalPartInfos = partInfos.stream().filter(this::isExternalReference).toList();
        externalPartInfos.forEach(partInfo -> scheduleDownload(messageId, messageEntityId, asyncNotif, partInfo, currentDomain));
    }

    private void scheduleDownload(String messageId, Long messageEntityId, boolean asyncNotif, PartInfo partInfo,
                                  Domain currentDomain) {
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
                    currentDomain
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
                                 String sourceUrl, String contentType) {
        try {
            LOG.debug("Starting download execution for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    messageId, contentId, messageEntityId, attachmentEntityId);

            // Use InputStream to avoid loading full content into memory (streaming)
            try (InputStream inputStream = getDownloadInputStream(sourceUrl)) {
                // Store content and trigger scheduling using an orchestrator
                payloadUploadOrchestratorService.storePayloadAndScheduleIfReady(
                        messageEntityId,
                        contentId,
                        inputStream,
                        contentType,
                        PayloadType.FILE_REFERENCE);
            }

        } catch (Exception e) {
            LOG.error("Failed to download payload from URL=[{}] for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    sourceUrl, messageId, contentId, messageEntityId, attachmentEntityId, e);

            String errorDetail = String.format("Failed to download attachment from URL [%s]: %s", sourceUrl, e.getMessage());
            createDownloadErrorLog(messageId, messageEntityId, sourceUrl, errorDetail);

            // Send PayloadProcessedEvent with errorMessage for FAILURE case
            sendPayloadDownloadFailedEvent(messageId, contentId, messageEntityId, sourceUrl, e.getMessage());
        }
    }

    private void createDownloadErrorLog(String messageId, Long messageEntityId, String sourceUrl, String errorDetail) {
        // Create an error log entry where the problem occurred
        try {
            UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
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
     * Get InputStream from URL - supports file:// and http:// schemes
     */
    private InputStream getDownloadInputStream(String sourceUrl) throws IOException {
        LOG.debug("Getting input stream from URL=[{}]", sourceUrl);

        URL url = new URL(sourceUrl);
        String protocol = url.getProtocol().toLowerCase();

        switch (protocol) {
            case PROTOCOL_FILE:
                return getFileStream(url);
            case PROTOCOL_HTTP:
            case PROTOCOL_HTTPS:
                return getHttpStream(sourceUrl);
            case PROTOCOL_FTP:
                return getFtpStream(url);
            default:
                throw new IllegalArgumentException("Unsupported URL protocol: " + protocol + ". Only " +
                        PROTOCOL_FILE + "://, " + PROTOCOL_HTTP + "://, " + PROTOCOL_HTTPS + ":// and " + PROTOCOL_FTP + ":// are supported.");
        }
    }

    /**
     * Get InputStream from file:// URL
     */
    private InputStream getFileStream(URL url) throws IOException {
        LOG.debug("Opening file stream from URL=[{}]", url);
        final Path filePath;
        try {
            // Use URI-based conversion so URL-encoded characters (eg: %20) are decoded properly.
            filePath = Path.of(url.toURI());
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw new IOException("Invalid file URL: " + url, e);
        }

        if (!Files.exists(filePath)) {
            throw new IOException("File not found: " + filePath.toAbsolutePath());
        }

        if (!Files.isReadable(filePath)) {
            throw new IOException("File not readable: " + filePath.toAbsolutePath());
        }

        return Files.newInputStream(filePath);
    }

    /**
     * Get InputStream from ftp:// URL
     */
    private InputStream getFtpStream(URL url) throws IOException {
        LOG.debug("Opening FTP stream from URL=[{}]", url);

        java.net.URLConnection urlConnection = url.openConnection();
        urlConnection.setConnectTimeout(30000);
        urlConnection.setReadTimeout(60000);

        return urlConnection.getInputStream();
    }

    /**
     * Get InputStream from http:// or https:// URL with timeout configuration.
     * Caller is responsible for closing the stream.
     */
    private InputStream getHttpStream(String url) throws IOException {
        LOG.debug("Opening HTTP stream from URL=[{}]", url);

        HttpGet httpGet = new HttpGet(url);
        CloseableHttpResponse response = httpClient.execute(httpGet);

        int statusCode = response.getStatusLine().getStatusCode();
        if (statusCode >= 200 && statusCode < 300) {
            // Wrap the entity content stream to ensure the HTTP response is closed when stream is closed
            return new AutoCloseableHttpInputStream(response.getEntity().getContent(), response);
        } else {
            // Close immediately on error
            try {
                response.close();
            } catch (Exception e) {
                LOG.warn("Error closing HTTP resources after error status", e);
            }
            throw new IOException("HTTP error " + statusCode + ": " + response.getStatusLine().getReasonPhrase() + " for URL: " + url);
        }
    }

    /**
     * Wrapper to close HTTP resources when the stream is closed
     */
    private static class AutoCloseableHttpInputStream extends java.io.FilterInputStream {
        private final CloseableHttpResponse response;

        protected AutoCloseableHttpInputStream(InputStream in, CloseableHttpResponse response) {
            super(in);
            this.response = response;
        }

        @Override
        public void close() throws IOException {
            try {
                super.close(); // Close the entity stream
            } finally {
                // Ensure parent resources are closed
                if (response != null) {
                    try {
                        response.close();
                    } catch (Exception e) { /* ignore */ }
                }
            }
        }
    }

    /**
     * Send PayloadSubmittedEvent to plugins when async download starts.
     * This allows plugins to track that a download has begun.
     */
    private void sendPayloadDownloadStartedEvent(String messageId, String contentId, Long messageEntityId,
                                                 String sourceUrl, boolean asyncNotif) {
        try {
            UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
            if (userMessage == null) {
                LOG.warn("Cannot send PayloadSubmittedEvent for download start - userMessage not found: messageEntityId=[{}]", messageEntityId);
                return;
            }

            // Get PartInfo to have all payload metadata
            PartInfo partInfo = partInfoService.findPartInfo(messageEntityId, contentId);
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

            // Send event through BackendNotificationService with FILE_REFERENCE type
            backendNotificationService.notifyPayloadSubmitted(userMessage, sourceUrl, partInfo, backendName, asyncNotif, PayloadType.FILE_REFERENCE);

        } catch (Exception e) {
            LOG.warn("Failed to send PayloadSubmittedEvent for download start: messageId=[{}], contentId=[{}]",
                    messageId, contentId, e);
        }
    }

    /**
     * Send PayloadProcessedEvent to plugins when async download fails.
     * Includes errorMessage in properties to distinguish from successful processing.
     */
    private void sendPayloadDownloadFailedEvent(String messageId, String contentId, Long messageEntityId,
                                                String sourceUrl, String errorMessage) {
        try {
            UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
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

            // Send new PayloadProcessingFailedEvent with FILE_REFERENCE type for download failure
            backendNotificationService.notifyPayloadProcessingFailed(
                    userMessage, contentId, errorMessage, PayloadType.FILE_REFERENCE, backendName, false);

            LOG.info("PayloadProcessingFailedEvent sent successfully for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId);

        } catch (Exception e) {
            LOG.warn("Failed to send PayloadProcessingFailedEvent for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId, e);
        }
    }

}
