package eu.domibus.core.payload;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.payload.MessagePayloadManagementService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.PayloadUploadSource;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.util.HttpUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;

/**
 * Implementation of asynchronous payload download service.
 * Downloads payloads from external URLs (file:// or http://) in background threads
 * and stores them using PartInfoService.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
@Service
public class AsyncPayloadDownloadServiceImpl implements AsyncPayloadDownloadService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AsyncPayloadDownloadServiceImpl.class);

    private final PartInfoService partInfoService;
    private final HttpUtil httpUtil;
    private final DomibusTaskExecutor domibusTaskExecutor;
    private final DomainContextProvider domainContextProvider;
    private final MessagePayloadManagementService messagePayloadManagementService;
    private final BackendNotificationService backendNotificationService;
    private final UserMessageService userMessageService;
    private final UserMessageLogDao userMessageLogDao;
    private final ErrorLogService errorLogService;

    public AsyncPayloadDownloadServiceImpl(PartInfoService partInfoService,
                                           HttpUtil httpUtil,
                                           DomibusTaskExecutor domibusTaskExecutor,
                                           DomainContextProvider domainContextProvider,
                                           MessagePayloadManagementService messagePayloadManagementService,
                                           BackendNotificationService backendNotificationService,
                                           UserMessageService userMessageService,
                                           UserMessageLogDao userMessageLogDao,
                                           ErrorLogService errorLogService) {
        this.partInfoService = partInfoService;
        this.httpUtil = httpUtil;
        this.domibusTaskExecutor = domibusTaskExecutor;
        this.domainContextProvider = domainContextProvider;
        this.messagePayloadManagementService = messagePayloadManagementService;
        this.backendNotificationService = backendNotificationService;
        this.userMessageService = userMessageService;
        this.userMessageLogDao = userMessageLogDao;
        this.errorLogService = errorLogService;
        LOG.info("AsyncPayloadDownloadService initialized");
    }

    @Override
    public void scheduleDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType) {
        LOG.info("Scheduling async download for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}] from URL=[{}]",
                messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);

        // Send PayloadSubmittedEvent with downloadStatus=STARTED
        sendPayloadDownloadStartedEvent(messageId, contentId, messageEntityId, sourceUrl, contentType);

        // Execute download in the background using DomibusTaskExecutor to preserve domain and security context
        domibusTaskExecutor.submitLongRunningTask(
                () -> executeDownload(messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl, contentType),
                domainContextProvider.getCurrentDomain(),
                null,
                (exception) -> {
                    LOG.error("Error executing  executeDownload", exception);
                });
    }

    /**
     * /**
     * Execute the actual download operation
     */
    private void executeDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType) {
        try {
            LOG.debug("Starting download execution for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    messageId, contentId, messageEntityId, attachmentEntityId);

            // Download content based on URL scheme
            byte[] content = downloadContent(sourceUrl);

            // Store content using PartInfoService (core service, not the Ext wrapper)
            // This uses native Domibus flow which handles:
            // - Storage through SPI
            // - Compression (if enabled)
            // - Encryption (if enabled)
            // - Size validation
            // - Backend notifications (PayloadSubmittedEvent sent to plugins)
            // Note: PayloadSubmittedEvent does NOT trigger auto-scheduling

            // Use unified payload management service for storage + scheduling
            messagePayloadManagementService.storeAndScheduleIfReady(
                    messageEntityId,
                    contentId,
                    content,
                    contentType,
                    PayloadUploadSource.ASYNC_DOWNLOADER);

        } catch (Exception e) {
            LOG.error("Failed to download payload from URL=[{}] for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    sourceUrl, messageId, contentId, messageEntityId, attachmentEntityId, e);

            // Create error log entry where the problem occurred
            try {
                UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
                if (userMessage != null) {
                    String errorDetail = String.format("Failed to download attachment from URL [%s]: %s",
                            sourceUrl, e.getMessage());
                    errorLogService.createErrorLog(messageId, ErrorCode.EBMS_0004, errorDetail,
                            MSHRole.SENDING, userMessage);
                    LOG.debug("Created error log entry for download failure: messageId=[{}]", messageId);
                } else {
                    LOG.warn("Cannot create error log - UserMessage not found for messageEntityId=[{}]", messageEntityId);
                }
            } catch (Exception ex) {
                LOG.warn("Failed to create error log entry for download failure: messageId=[{}]", messageId, ex);
            }

            // Send PayloadProcessedEvent with errorMessage for FAILURE case
            sendPayloadDownloadFailedEvent(messageId, contentId, messageEntityId, sourceUrl, e.getMessage());
        }
    }

    /**
     * Download content from URL - supports file:// and http:// schemes
     */
    private byte[] downloadContent(String sourceUrl) throws IOException {
        LOG.debug("Downloading content from URL=[{}]", sourceUrl);

        URL url = new URL(sourceUrl);
        String protocol = url.getProtocol().toLowerCase();

        if ("file".equals(protocol)) {
            return downloadFromFile(url);
        } else if ("http".equals(protocol) || "https".equals(protocol)) {
            return downloadFromHttp(sourceUrl);
        } else {
            throw new IllegalArgumentException("Unsupported URL protocol: " + protocol + ". Only file://, http://, and https:// are supported.");
        }
    }

    /**
     * Download content from file:// URL
     */
    private byte[] downloadFromFile(URL url) throws IOException {
        LOG.debug("Downloading from file URL=[{}]", url);
        File file = new File(url.getPath());

        if (!file.exists()) {
            throw new IOException("File not found: " + file.getAbsolutePath());
        }

        if (!file.canRead()) {
            throw new IOException("File not readable: " + file.getAbsolutePath());
        }

        return Files.readAllBytes(file.toPath());
    }

    /**
     * Download content from http:// or https:// URL with timeout configuration.
     * Timeouts prevent indefinite hanging on unreachable or slow servers.
     */
    private byte[] downloadFromHttp(String url) throws IOException {
        LOG.debug("Downloading from HTTP URL=[{}]", url);

        // Configure timeouts to prevent indefinite hanging
        // - connectTimeout: time to establish TCP connection (30s)
        // - socketTimeout: time to read data from socket (60s) 
        // - connectionRequestTimeout: time to get connection from pool (10s)
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectTimeout(30000)           // 30 seconds to establish connection
                .setSocketTimeout(60000)            // 60 seconds to read data
                .setConnectionRequestTimeout(10000) // 10 seconds to get connection from pool
                .build();

        try (CloseableHttpClient httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build()) {
            
            HttpGet httpGet = new HttpGet(url);

            try (CloseableHttpResponse response = httpClient.execute(httpGet)) {
                int statusCode = response.getStatusLine().getStatusCode();

                if (statusCode >= 200 && statusCode < 300) {
                    // Success - return content
                    return EntityUtils.toByteArray(response.getEntity());
                } else {
                    // Error - throw exception with status code
                    String reasonPhrase = response.getStatusLine().getReasonPhrase();
                    throw new IOException("HTTP error " + statusCode + ": " + reasonPhrase + " for URL: " + url);
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            // Explicit timeout exception for better error messages
            throw new IOException("Timeout downloading from URL: " + url + " (read timeout after 60s)", e);
        } catch (org.apache.http.conn.ConnectTimeoutException e) {
            // Connection timeout
            throw new IOException("Timeout connecting to URL: " + url + " (connection timeout after 30s)", e);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Failed to download from HTTP URL: " + url, e);
        }
    }

    /**
     * Send PayloadSubmittedEvent to plugins when async download starts.
     * This allows plugins to track that a download has begun.
     */
    private void sendPayloadDownloadStartedEvent(String messageId, String contentId, Long messageEntityId,
                                                 String sourceUrl, String contentType) {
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

            // Send event through BackendNotificationService (no custom properties needed for START)
            backendNotificationService.notifyPayloadSubmitted(userMessage, sourceUrl, partInfo, backendName, false);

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

            // Send new PayloadProcessingFailedEvent (upload=false for download failure)
            backendNotificationService.notifyPayloadProcessingFailed(
                userMessage, contentId, errorMessage, false, backendName, false);

            LOG.info("PayloadProcessingFailedEvent sent successfully for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId);

        } catch (Exception e) {
            LOG.warn("Failed to send PayloadProcessingFailedEvent for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId, e);
        }
    }

}
