package eu.domibus.core.payload;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.message.PayloadUploadOrchestratorService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.util.HttpUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.PayloadType;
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
 * Implementation of an asynchronous payload download service.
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
    private final DomibusTaskExecutor domibusTaskExecutor;
    private final DomainContextProvider domainContextProvider;
    private final PayloadUploadOrchestratorService payloadUploadOrchestratorService;
    private final BackendNotificationService backendNotificationService;
    private final UserMessageService userMessageService;
    private final UserMessageLogDao userMessageLogDao;
    private final ErrorLogService errorLogService;

    public AsyncPayloadDownloadServiceImpl(PartInfoService partInfoService,
                                           DomibusTaskExecutor domibusTaskExecutor,
                                           DomainContextProvider domainContextProvider,
                                           PayloadUploadOrchestratorService payloadUploadOrchestratorService,
                                           BackendNotificationService backendNotificationService,
                                           UserMessageService userMessageService,
                                           UserMessageLogDao userMessageLogDao,
                                           ErrorLogService errorLogService) {
        this.partInfoService = partInfoService;
        this.domibusTaskExecutor = domibusTaskExecutor;
        this.domainContextProvider = domainContextProvider;
        this.payloadUploadOrchestratorService = payloadUploadOrchestratorService;
        this.backendNotificationService = backendNotificationService;
        this.userMessageService = userMessageService;
        this.userMessageLogDao = userMessageLogDao;
        this.errorLogService = errorLogService;
    }

    @Override
    public void scheduleDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType, boolean asyncNotif) {
        LOG.info("Scheduling async download for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}] from URL=[{}]",
                messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);

        // Send PayloadSubmittedEvent with downloadStatus=STARTED
        sendPayloadDownloadStartedEvent(messageId, contentId, messageEntityId, sourceUrl, asyncNotif);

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

            // Use InputStream to avoid loading full content into memory (streaming)
            try (java.io.InputStream inputStream = getDownloadInputStream(sourceUrl)) {
                // Store content and trigger scheduling using an orchestrator
                // Use FILE_REFERENCE type for async downloads
                payloadUploadOrchestratorService.storePayloadAndSchedeIfReady(
                        messageEntityId,
                        contentId,
                        inputStream,
                        contentType,
                        eu.domibus.api.model.PayloadType.FILE_REFERENCE);
            }

        } catch (Exception e) {
            LOG.error("Failed to download payload from URL=[{}] for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    sourceUrl, messageId, contentId, messageEntityId, attachmentEntityId, e);

            // Create an error log entry where the problem occurred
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
     * Get InputStream from URL - supports file:// and http:// schemes
     */
    private java.io.InputStream getDownloadInputStream(String sourceUrl) throws IOException {
        LOG.debug("Getting input stream from URL=[{}]", sourceUrl);

        URL url = new URL(sourceUrl);
        String protocol = url.getProtocol().toLowerCase();

        if ("file".equals(protocol)) {
            return getFileStream(url);
        } else if ("http".equals(protocol) || "https".equals(protocol)) {
            return getHttpStream(sourceUrl);
        } else {
            throw new IllegalArgumentException("Unsupported URL protocol: " + protocol + ". Only file://, http://, and https:// are supported.");
        }
    }

    /**
     * Get InputStream from file:// URL
     */
    private java.io.InputStream getFileStream(URL url) throws IOException {
        LOG.debug("Opening file stream from URL=[{}]", url);
        File file = new File(url.getPath());

        if (!file.exists()) {
            throw new IOException("File not found: " + file.getAbsolutePath());
        }

        if (!file.canRead()) {
            throw new IOException("File not readable: " + file.getAbsolutePath());
        }

        return Files.newInputStream(file.toPath());
    }

    /**
     * Get InputStream from http:// or https:// URL with timeout configuration.
     * Caller is responsible for closing the stream.
     */
    private java.io.InputStream getHttpStream(String url) throws IOException {
        LOG.debug("Opening HTTP stream from URL=[{}]", url);

        // Configure timeouts
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectTimeout(30000)
                .setSocketTimeout(60000)
                .setConnectionRequestTimeout(10000)
                .build();

        // We cannot use try-with-resources here for the client because we need to return the stream
        // The HttpClient must be kept open generally, but HttpClients.custom().build() creates a CloseableHttpClient
        // Ideally we should use a shared HttpClient bean. For now, creating one per request.
        // WARNING: CloseableHttpClient usually closes the stream when the client is closed.
        // We will return the content stream directly from the response.
        
        // REFACTOR: To strictly close resources, we should copy to a temporary buffer or use a shared client.
        // For 'streaming', we rely on the caller to close the InputStream.
        // But if we close the HttpClient, the stream might break depending on implementation.
        // Apache HttpClient 4.5: Closing the client closes connection manager.
        
        // Solution: Use URL.openStream() for simple cases OR use a shared HttpClient service.
        // Given dependencies, let's use standard URL connection for simplicity and stream support if requirements allow,
        // BUT we need timeouts.
        
        // Apache implementation adapted for streaming:
        CloseableHttpClient httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build();
        
        HttpGet httpGet = new HttpGet(url);
        CloseableHttpResponse response = httpClient.execute(httpGet);
        
        int statusCode = response.getStatusLine().getStatusCode();
        if (statusCode >= 200 && statusCode < 300) {
            // Wrap the entity content stream to ensure response/client are closed when stream is closed
            // This is a custom wrapper to bridge the lifecycle
            return new AutoCloseableHttpInputStream(response.getEntity().getContent(), response, httpClient);
        } else {
            // Close immediately on error
            try {
                response.close();
                httpClient.close();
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
        private final CloseableHttpClient httpClient;

        protected AutoCloseableHttpInputStream(java.io.InputStream in, CloseableHttpResponse response, CloseableHttpClient httpClient) {
            super(in);
            this.response = response;
            this.httpClient = httpClient;
        }

        @Override
        public void close() throws IOException {
            try {
                super.close(); // Close the entity stream
            } finally {
                // Ensure parent resources are closed
                if (response != null) {
                    try { response.close(); } catch (Exception e) { /* ignore */ }
                }
                if (httpClient != null) {
                    try { httpClient.close(); } catch (Exception e) { /* ignore */ }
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
            backendNotificationService.notifyPayloadSubmitted(userMessage, sourceUrl, partInfo, backendName, asyncNotif, eu.domibus.api.model.PayloadType.FILE_REFERENCE);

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
                userMessage, contentId, errorMessage, eu.domibus.api.model.PayloadType.FILE_REFERENCE, backendName, false);

            LOG.info("PayloadProcessingFailedEvent sent successfully for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId);

        } catch (Exception e) {
            LOG.warn("Failed to send PayloadProcessingFailedEvent for download failure: messageId=[{}], contentId=[{}]",
                    messageId, contentId, e);
        }
    }

}
