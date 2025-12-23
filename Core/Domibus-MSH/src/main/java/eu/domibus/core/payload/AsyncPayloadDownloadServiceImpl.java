package eu.domibus.core.payload;

import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.util.HttpUtil;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.handler.PayloadDownloadListener;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.util.List;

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
    
    // Property key for error message in PayloadProcessedEvent (for failed downloads)
    private static final String ERROR_MESSAGE_KEY = "errorMessage";

    private final PartInfoService partInfoService;
    private final HttpUtil httpUtil;
    private final DomibusTaskExecutor domibusTaskExecutor;
    private final DomainContextProvider domainContextProvider;
    private final List<PayloadDownloadListener> downloadListeners;
    private final MessageSchedulingService messageSchedulingService;
    private final BackendNotificationService backendNotificationService;
    private final UserMessageService userMessageService;
    private final UserMessageLogDao userMessageLogDao;

    public AsyncPayloadDownloadServiceImpl(PartInfoService partInfoService,
                                           HttpUtil httpUtil,
                                           DomibusTaskExecutor domibusTaskExecutor,
                                           DomainContextProvider domainContextProvider,
                                           List<PayloadDownloadListener> downloadListeners,
                                           MessageSchedulingService messageSchedulingService,
                                           BackendNotificationService backendNotificationService,
                                           UserMessageService userMessageService,
                                           UserMessageLogDao userMessageLogDao) {
        this.partInfoService = partInfoService;
        this.httpUtil = httpUtil;
        this.domibusTaskExecutor = domibusTaskExecutor;
        this.domainContextProvider = domainContextProvider;
        this.downloadListeners = downloadListeners;
        this.messageSchedulingService = messageSchedulingService;
        this.backendNotificationService = backendNotificationService;
        this.userMessageService = userMessageService;
        this.userMessageLogDao = userMessageLogDao;
        LOG.info("AsyncPayloadDownloadService initialized with {} listener(s)", downloadListeners.size());
    }

    @Override
    public void scheduleDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType) {
        LOG.info("Scheduling async download for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}] from URL=[{}]",
                messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);

        // Notify listeners that download is starting (backward compatibility)
        notifyDownloadStarted(messageId, contentId);
        
        // NEW: Send PayloadSubmittedEvent with downloadStatus=STARTED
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

            // Notify listeners of download progress
            notifyDownloadProgress(messageId, contentId, (long) content.length);

            // Store content using PartInfoService (core service, not the Ext wrapper)
            // This uses native Domibus flow which handles:
            // - Storage through SPI
            // - Compression (if enabled)
            // - Encryption (if enabled)
            // - Size validation
            // - Backend notifications (PayloadSubmittedEvent sent to plugins)
            // Note: PayloadSubmittedEvent does NOT trigger auto-scheduling
            partInfoService.storePayloadContent(messageEntityId, contentId, content, contentType);

            LOG.info("Successfully downloaded and stored payload using native flow: messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}], bytes=[{}]",
                    messageId, contentId, messageEntityId, attachmentEntityId, content.length);

            // Notify listeners of successful completion (backward compatibility)
            notifyDownloadCompleted(messageId, contentId, true, null);
            
            // NOTE: PayloadProcessedEvent was already sent automatically by storePayloadContent() → storeOutgoingPayload()
            // No need to send it manually for SUCCESS case

            // Explicitly check if all payloads are ready and schedule message for sending
            // Note: scheduleIfAllPayloadsReady() only schedules if message status is CREATED
            // Messages in draft/manual mode remain in CREATED until explicitly triggered
            try {
                boolean scheduled = messageSchedulingService.scheduleIfAllPayloadsReady(messageEntityId);
                if (scheduled) {
                    LOG.info("Message scheduled for sending after download completion: messageId=[{}], messageEntityId=[{}]", 
                            messageId, messageEntityId);
                } else {
                    LOG.debug("Message not scheduled yet (some payloads still missing): messageId=[{}], messageEntityId=[{}]", 
                            messageId, messageEntityId);
                }
            } catch (Exception e) {
                LOG.error("Failed to schedule message after download: messageId=[{}], messageEntityId=[{}]", 
                        messageId, messageEntityId, e);
            }

        } catch (Exception e) {
            LOG.error("Failed to download payload from URL=[{}] for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    sourceUrl, messageId, contentId, messageEntityId, attachmentEntityId, e);

            // Notify listeners of failed completion (backward compatibility)
            notifyDownloadCompleted(messageId, contentId, false, e.getMessage());
            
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
     * Download content from http:// or https:// URL
     */
    private byte[] downloadFromHttp(String url) throws IOException {
        LOG.debug("Downloading from HTTP URL=[{}]", url);

        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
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
                LOG.warn("Cannot send PayloadProcessedEvent for download failure - userMessage not found: messageEntityId=[{}]", messageEntityId);
                return;
            }
            
            // Get PartInfo to have all payload metadata
            PartInfo partInfo = partInfoService.findPartInfo(messageEntityId, contentId);
            if (partInfo == null) {
                LOG.warn("Cannot send PayloadProcessedEvent for download failure - partInfo not found: contentId=[{}]", contentId);
                return;
            }
            
            // Get backend name from user message log
            final UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(messageEntityId);
            if (userMessageLog == null) {
                LOG.warn("Cannot send PayloadProcessedEvent for download failure - userMessageLog not found: messageEntityId=[{}]", messageEntityId);
                return;
            }
            String backendName = userMessageLog.getBackend();
            
            LOG.debug("Sending PayloadProcessedEvent with errorMessage for failed download: messageId=[{}], contentId=[{}]", 
                    messageId, contentId);
            
            // Create custom properties with error message
            Map<String, String> customProperties = new HashMap<>();
            if (errorMessage != null) {
                customProperties.put(ERROR_MESSAGE_KEY, errorMessage);
            }
            
            // Send event through BackendNotificationService with custom properties
            backendNotificationService.notifyPayloadProcessedWithProperties(userMessage, sourceUrl, partInfo, backendName, false, customProperties);
            
        } catch (Exception e) {
            LOG.warn("Failed to send PayloadProcessedEvent for download failure: messageId=[{}], contentId=[{}]", 
                    messageId, contentId, e);
        }
    }

    /**
     * Notify all registered listeners that download has started
     */
    private void notifyDownloadStarted(String messageId, String contentId) {
        if (downloadListeners.isEmpty()) {
            return;
        }
        LOG.debug("Notifying {} listener(s) that download started for messageId=[{}], contentId=[{}]",
                downloadListeners.size(), messageId, contentId);

        for (PayloadDownloadListener listener : downloadListeners) {
            try {
                listener.onDownloadStarted(messageId, contentId);
            } catch (Exception e) {
                LOG.warn("Listener [{}] failed to handle onDownloadStarted: {}",
                        listener.getClass().getSimpleName(), e.getMessage(), e);
            }
        }
    }


    /**
     * Notify all registered listeners about download progress
     */
    private void notifyDownloadProgress(String messageId, String contentId, long bytesDownloaded) {
        if (downloadListeners.isEmpty()) {
            return;
        }

        for (PayloadDownloadListener listener : downloadListeners) {
            try {
                listener.onDownloadProgress(messageId, contentId, bytesDownloaded);
            } catch (Exception e) {
                LOG.warn("Listener [{}] failed to handle onDownloadProgress: {}",
                        listener.getClass().getSimpleName(), e.getMessage(), e);
            }
        }
    }

    /**
     * Notify all registered listeners that download has completed
     */
    private void notifyDownloadCompleted(String messageId, String contentId, boolean success, String errorMessage) {
        if (downloadListeners.isEmpty()) {
            return;
        }
        LOG.debug("Notifying {} listener(s) that download completed for messageId=[{}], contentId=[{}], success=[{}]",
                downloadListeners.size(), messageId, contentId, success);

        for (PayloadDownloadListener listener : downloadListeners) {
            try {
                listener.onDownloadCompleted(messageId, contentId, success, errorMessage);
            } catch (Exception e) {
                LOG.warn("Listener [{}] failed to handle onDownloadCompleted: {}",
                        listener.getClass().getSimpleName(), e.getMessage(), e);
            }
        }
    }
}
