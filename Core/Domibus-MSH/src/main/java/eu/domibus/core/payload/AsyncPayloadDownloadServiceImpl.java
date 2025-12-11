package eu.domibus.core.payload;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.util.HttpUtil;
import eu.domibus.ext.services.PayloadExtService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.handler.PayloadDownloadListener;
import org.apache.http.HttpResponse;
import org.apache.http.HttpStatus;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.util.List;

/**
 * Implementation of asynchronous payload download service.
 * Downloads payloads from external URLs (file:// or http://) in background threads
 * and stores them using PayloadExtService.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
@Service
public class AsyncPayloadDownloadServiceImpl implements AsyncPayloadDownloadService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AsyncPayloadDownloadServiceImpl.class);

    private final PayloadExtService payloadExtService;
    private final HttpUtil httpUtil;
    private final DomibusTaskExecutor domibusTaskExecutor;
    private final DomainContextProvider domainContextProvider;
    private final List<PayloadDownloadListener> downloadListeners;

    public AsyncPayloadDownloadServiceImpl(PayloadExtService payloadExtService, 
                                           HttpUtil httpUtil,
                                           DomibusTaskExecutor domibusTaskExecutor,
                                           DomainContextProvider domainContextProvider,
                                           List<PayloadDownloadListener> downloadListeners) {
        this.payloadExtService = payloadExtService;
        this.httpUtil = httpUtil;
        this.domibusTaskExecutor = domibusTaskExecutor;
        this.domainContextProvider = domainContextProvider;
        this.downloadListeners = downloadListeners;
        LOG.info("AsyncPayloadDownloadService initialized with {} listener(s)", downloadListeners.size());
    }

    @Override
    public void scheduleDownload(String messageId, String contentId,
                                 Long messageEntityId, Long attachmentEntityId,
                                 String sourceUrl, String contentType) {
        LOG.info("Scheduling async download for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}] from URL=[{}]",
                messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl);

        // Notify listeners that download is starting
        notifyDownloadStarted(messageId, contentId);

        // Execute download in background using DomibusTaskExecutor to preserve domain and security context
        domibusTaskExecutor.submitCallable(() -> {
            executeDownload(messageId, contentId, messageEntityId, attachmentEntityId, sourceUrl, contentType);
            return null;
        }, domainContextProvider.getCurrentDomain(), 
        org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication(),
        eu.domibus.api.multitenancy.ExecutorWaitPolicy.NO_WAIT, null, null, null);
    }

    /**
    /**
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

            // Store content using PayloadExtService
            // Note: cid should be the attachment content ID, mimeType from contentType parameter
            String cid = "attachment-" + attachmentEntityId;
            payloadExtService.storePayloadContent(messageEntityId, cid, content, contentType);

            LOG.info("Successfully downloaded and stored payload: messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}], bytes=[{}], cid=[{}]",
                    messageId, contentId, messageEntityId, attachmentEntityId, content.length, cid);

            // Notify listeners of successful completion
            notifyDownloadCompleted(messageId, contentId, true, null);

        } catch (Exception e) {
            LOG.error("Failed to download payload from URL=[{}] for messageId=[{}], contentId=[{}], messageEntityId=[{}], attachmentEntityId=[{}]",
                    sourceUrl, messageId, contentId, messageEntityId, attachmentEntityId, e);

            // Notify listeners of failed completion
            notifyDownloadCompleted(messageId, contentId, false, e.getMessage());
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
