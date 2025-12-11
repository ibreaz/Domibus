package eu.domibus.core.payload;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.plugin.handler.PayloadDownloadListener;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.test.context.support.WithMockUser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.github.tomakehurst.wiremock.client.WireMock.*;

/**
 * Integration test for AsyncPayloadDownloadService.
 * Tests async download from file:// and http:// URLs using callbacks.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
@WireMockTest
public class AsyncPayloadDownloadIT extends AbstractTomcatTestIT {

    @Autowired
    private AsyncPayloadDownloadService asyncPayloadDownloadService;

    @Autowired
    private MessageDaoTestUtil messageDaoTestUtil;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private UserMessageService userMessageService;

    @TempDir
    Path tempDir;

    /**
     * Test listener configuration to capture download events.
     */
    @Configuration
    static class TestListenerConfig {
        @Bean
        public TestPayloadDownloadListener testPayloadDownloadListener() {
            return new TestPayloadDownloadListener();
        }
    }

    /**
     * Test listener that captures download events for verification.
     */
    static class TestPayloadDownloadListener implements PayloadDownloadListener {
        private CountDownLatch completionLatch;
        private AtomicBoolean success = new AtomicBoolean(false);
        private AtomicReference<String> errorMessage = new AtomicReference<>();
        private String expectedMessageId;

        public void reset(String messageId) {
            this.expectedMessageId = messageId;
            this.completionLatch = new CountDownLatch(1);
            this.success.set(false);
            this.errorMessage.set(null);
        }

        @Override
        public void onDownloadStarted(String messageId, String contentId) {
            // Not used in tests
        }

        @Override
        public void onDownloadProgress(String messageId, String contentId, long bytesDownloaded) {
            // Not used in tests
        }

        @Override
        public void onDownloadCompleted(String messageId, String contentId, boolean success, String errorMessage) {
            if (messageId.equals(expectedMessageId)) {
                this.success.set(success);
                this.errorMessage.set(errorMessage);
                completionLatch.countDown();
            }
        }

        public boolean await(long timeout, TimeUnit unit) throws InterruptedException {
            return completionLatch.await(timeout, unit);
        }

        public boolean isSuccess() {
            return success.get();
        }

        public String getErrorMessage() {
            return errorMessage.get();
        }
    }

    @Autowired
    private TestPayloadDownloadListener testListener;

    /**
     * Test async download from file:// URL.
     * Verifies:
     * - Download completes successfully via callback
     */
    @Test
    @WithMockUser(username = "test_user", roles = {"AP_ADMIN"})
    public void testAsyncDownloadFromFileUrl() throws Exception {
        // Given - create a test file with content
        String fileContent = "<?xml version=\"1.0\"?><invoice>Test invoice content</invoice>";
        Path sourceFile = tempDir.resolve("source-payload.xml");
        Files.write(sourceFile, fileContent.getBytes(StandardCharsets.UTF_8));
        String fileUrl = "file://" + sourceFile.toAbsolutePath();

        String messageId = "msg-file-123@domibus.eu";
        String contentId = "cid:invoice";
        String contentType = "text/xml";

        // Create persistent message entity
        UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                messageId, new Date(), MSHRole.SENDING, MessageStatus.CREATED, 
                false, false, "default", null, false);
        Long messageEntityId = userMessageLog.getUserMessage().getEntityId();
        Long attachmentEntityId = 10L; // Mock attachment ID

        // Create PartInfo for the attachment
        UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:attachment-" + attachmentEntityId);
        partInfo.setMime(contentType);
        partInfoService.create(partInfo, userMessage);

        testListener.reset(messageId);

        // When - schedule async download
        asyncPayloadDownloadService.scheduleDownload(
                messageId, contentId, messageEntityId, attachmentEntityId, fileUrl, contentType);

        // Wait for completion callback
        boolean completed = testListener.await(10, TimeUnit.SECONDS);

        // Then - verify success
        Assertions.assertTrue(completed, "Download should complete within timeout");
        Assertions.assertTrue(testListener.isSuccess(), "Download should succeed");
        Assertions.assertNull(testListener.getErrorMessage(), "No error message on success");
    }

    /**
     * Test async download from http:// URL using WireMock.
     * Verifies:
     * - HTTP download completes successfully via callback
     */
    @Test
    @WithMockUser(username = "test_user", roles = {"AP_ADMIN"})
    public void testAsyncDownloadFromHttpUrl(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        // Given - mock HTTP server with test content
        String responseContent = "<data>HTTP downloaded content</data>";
        stubFor(get(urlEqualTo("/api/payload/invoice.xml"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/xml")
                        .withBody(responseContent)));

        String httpUrl = "http://localhost:" + wmRuntimeInfo.getHttpPort() + "/api/payload/invoice.xml";
        String messageId = "msg-http-456@domibus.eu";
        String contentId = "cid:data";

        // Create persistent message entity
        UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                messageId, new Date(), MSHRole.SENDING, MessageStatus.CREATED, 
                false, false, "default", null, false);
        Long messageEntityId = userMessageLog.getUserMessage().getEntityId();
        Long attachmentEntityId = 20L; // Mock attachment ID

        // Create PartInfo for the attachment
        UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:attachment-" + attachmentEntityId);
        partInfo.setMime("application/xml");
        partInfoService.create(partInfo, userMessage);

        testListener.reset(messageId);

        // When - schedule async download
        asyncPayloadDownloadService.scheduleDownload(
                messageId, contentId, messageEntityId, attachmentEntityId, httpUrl, "application/xml");

        // Wait for completion callback
        boolean completed = testListener.await(10, TimeUnit.SECONDS);

        // Then - verify success
        Assertions.assertTrue(completed, "Download should complete within timeout");
        Assertions.assertTrue(testListener.isSuccess(), "HTTP download should succeed");
        Assertions.assertNull(testListener.getErrorMessage(), "No error message on success");

        // Verify WireMock received the request
        verify(getRequestedFor(urlEqualTo("/api/payload/invoice.xml")));
    }

    /**
     * Test async download failure - file not found.
     * Verifies:
     * - Download fails gracefully via callback
     * - Error message is provided
     */
    @Test
    public void testAsyncDownloadFromFileUrl_NotFound() throws Exception {
        // Given - non-existent file URL
        String fileUrl = "file:///tmp/nonexistent-" + System.currentTimeMillis() + ".xml";
        String messageId = "msg-notfound-789@domibus.eu";
        String contentId = "cid:missing";

        // Create persistent message entity
        UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                messageId, new Date(), MSHRole.SENDING, MessageStatus.CREATED, 
                false, false, "default", null, false);
        Long messageEntityId = userMessageLog.getUserMessage().getEntityId();
        Long attachmentEntityId = 30L; // Mock attachment ID

        // Create PartInfo for the attachment
        UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:attachment-" + attachmentEntityId);
        partInfo.setMime("text/xml");
        partInfoService.create(partInfo, userMessage);

        testListener.reset(messageId);

        // When - schedule async download
        asyncPayloadDownloadService.scheduleDownload(
                messageId, contentId, messageEntityId, attachmentEntityId, fileUrl, "text/xml");

        // Wait for completion callback
        boolean completed = testListener.await(10, TimeUnit.SECONDS);

        // Then - verify failure
        Assertions.assertTrue(completed, "Download should complete within timeout");
        Assertions.assertFalse(testListener.isSuccess(), "Download should fail for non-existent file");
        Assertions.assertNotNull(testListener.getErrorMessage(), "Error message should be present");
        Assertions.assertTrue(testListener.getErrorMessage().contains("not found") ||
                        testListener.getErrorMessage().contains("does not exist"),
                "Error message should indicate file not found");
    }

    /**
     * Test async download failure - HTTP 404.
     * Verifies:
     * - HTTP error is handled properly via callback
     */
    @Test
    @WithMockUser(username = "test_user", roles = {"AP_ADMIN"})
    public void testAsyncDownloadFromHttpUrl_NotFound(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        // Given - mock HTTP server returning 404
        stubFor(get(urlEqualTo("/api/payload/missing.xml"))
                .willReturn(aResponse()
                        .withStatus(404)
                        .withBody("Not Found")));

        String httpUrl = "http://localhost:" + wmRuntimeInfo.getHttpPort() + "/api/payload/missing.xml";
        String messageId = "msg-http404-999@domibus.eu";
        String contentId = "cid:notfound";

        // Create persistent message entity
        UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                messageId, new Date(), MSHRole.SENDING, MessageStatus.CREATED, 
                false, false, "default", null, false);
        Long messageEntityId = userMessageLog.getUserMessage().getEntityId();
        Long attachmentEntityId = 40L; // Mock attachment ID

        // Create PartInfo for the attachment
        UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:attachment-" + attachmentEntityId);
        partInfo.setMime("application/xml");
        partInfoService.create(partInfo, userMessage);

        testListener.reset(messageId);

        // When - schedule async download
        asyncPayloadDownloadService.scheduleDownload(
                messageId, contentId, messageEntityId, attachmentEntityId, httpUrl, "application/xml");

        // Wait for completion callback
        boolean completed = testListener.await(10, TimeUnit.SECONDS);

        // Then - verify failure
        Assertions.assertTrue(completed, "Download should complete within timeout");
        Assertions.assertFalse(testListener.isSuccess(), "Download should fail for HTTP 404");
        Assertions.assertNotNull(testListener.getErrorMessage(), "Error message should be present");

        // Verify WireMock received the request
        verify(getRequestedFor(urlEqualTo("/api/payload/missing.xml")));
    }

    /**
     * Test large file download.
     * Verifies:
     * - Large file downloads complete successfully via callback
     */
    @Test
    @WithMockUser(username = "test_user", roles = {"AP_ADMIN"})
    public void testDownloadLargeFile(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        // Given - mock HTTP server with larger content
        byte[] largeContent = new byte[1024 * 100]; // 100 KB
        for (int i = 0; i < largeContent.length; i++) {
            largeContent[i] = (byte) (i % 256);
        }

        stubFor(get(urlEqualTo("/api/payload/large.bin"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/octet-stream")
                        .withBody(largeContent)));

        String httpUrl = "http://localhost:" + wmRuntimeInfo.getHttpPort() + "/api/payload/large.bin";
        String messageId = "msg-progress-111@domibus.eu";
        String contentId = "cid:large";

        // Create persistent message entity
        UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                messageId, new Date(), MSHRole.SENDING, MessageStatus.CREATED, 
                false, false, "default", null, false);
        Long messageEntityId = userMessageLog.getUserMessage().getEntityId();
        Long attachmentEntityId = 50L; // Mock attachment ID

        // Create PartInfo for the attachment
        UserMessage userMessage = userMessageService.getByMessageEntityId(messageEntityId);
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:attachment-" + attachmentEntityId);
        partInfo.setMime("application/octet-stream");
        partInfoService.create(partInfo, userMessage);

        testListener.reset(messageId);

        // When - schedule async download
        asyncPayloadDownloadService.scheduleDownload(
                messageId, contentId, messageEntityId, attachmentEntityId, httpUrl, "application/octet-stream");

        // Wait for completion callback
        boolean completed = testListener.await(15, TimeUnit.SECONDS);

        // Then - verify success
        Assertions.assertTrue(completed, "Download should complete within timeout");
        Assertions.assertTrue(testListener.isSuccess(), "Download should succeed");
        Assertions.assertNull(testListener.getErrorMessage(), "No error message on success");
    }
}
