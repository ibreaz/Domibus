package eu.domibus.core.message.compression;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.dictionary.PartPropertyDictionaryService;
import eu.domibus.core.message.splitandjoin.SplitAndJoinConfigurationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CompressionService#handleCompression}: the part properties of a compressed payload and the log
 * written when a payload is not compressed although its leg requires compression;
 * and for {@link CompressionService#handleDecompression}: the part properties of a received compressed payload.
 *
 * @author maierga
 * @since 6.0
 */
@ExtendWith(MockitoExtension.class)
class CompressionServiceTest {

    private static final String MESSAGE_ID = "message-id@domibus.eu";
    private static final String HREF = "cid:message";
    private static final String COMPRESSION_SKIPPED_LOG = "Payload [" + HREF + "] of message [" + MESSAGE_ID + "] is not compressed although the leg requires compression";

    @Mock
    private CompressionMimeTypeBlacklist blacklist;
    @Mock
    private SplitAndJoinConfigurationService splitAndJoinConfigurationService;
    @Mock
    private PartPropertyDictionaryService partPropertyDictionaryService;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private LegConfiguration legConfiguration;

    private CompressionService compressionService;
    private Logger compressionServiceLogger;
    private Level originalLevel;
    private ListAppender<ILoggingEvent> compressionServiceLogs;

    @BeforeEach
    void setUp() {
        compressionService = new CompressionService(blacklist, splitAndJoinConfigurationService, partPropertyDictionaryService, domibusPropertyProvider);
        startCollectingCompressionServiceLogs();
    }

    @AfterEach
    void tearDown() {
        compressionServiceLogger.detachAppender(compressionServiceLogs);
        compressionServiceLogger.setLevel(originalLevel);
    }

    @Test
    void handleCompression_logsReason_whenMimeTypeIsOnBlacklist() throws EbMS3Exception {
        // given
        when(legConfiguration.isCompressPayloads()).thenReturn(true);
        when(splitAndJoinConfigurationService.useSplitAndJoin(legConfiguration)).thenReturn(false);
        when(blacklist.getEntries()).thenReturn(List.of("image/jpeg"));
        PartInfo partInfo = partInfoWithMimeType("image/jpeg");

        // when
        boolean compressed = compressionService.handleCompression(MESSAGE_ID, partInfo, legConfiguration);

        // then
        assertFalse(compressed);
        assertCompressionSkippedLoggedOnce("mime type [image/jpeg] is on the compression blacklist");
    }

    @Test
    void handleCompression_logsReason_whenPayloadIsInBody() throws EbMS3Exception {
        // given
        when(legConfiguration.isCompressPayloads()).thenReturn(true);
        PartInfo partInfo = partInfoWithMimeType("text/xml");
        partInfo.setInBody(true);

        // when
        boolean compressed = compressionService.handleCompression(MESSAGE_ID, partInfo, legConfiguration);

        // then
        assertFalse(compressed);
        assertCompressionSkippedLoggedOnce("payloads in the SOAP body are not compressed");
    }

    @Test
    void handleCompression_logsReason_whenLegUsesSplitAndJoin() throws EbMS3Exception {
        // given
        when(legConfiguration.isCompressPayloads()).thenReturn(true);
        when(splitAndJoinConfigurationService.useSplitAndJoin(legConfiguration)).thenReturn(true);
        PartInfo partInfo = partInfoWithMimeType("text/xml");

        // when
        boolean compressed = compressionService.handleCompression(MESSAGE_ID, partInfo, legConfiguration);

        // then
        assertFalse(compressed);
        assertCompressionSkippedLoggedOnce("the leg uses split and join, which compresses the whole multipart message");
    }

    @Test
    void handleCompression_doesNotLogReason_whenLegDoesNotCompressPayloads() throws EbMS3Exception {
        // given
        when(legConfiguration.isCompressPayloads()).thenReturn(false);
        PartInfo partInfo = partInfoWithMimeType("text/xml");

        // when
        boolean compressed = compressionService.handleCompression(MESSAGE_ID, partInfo, legConfiguration);

        // then
        assertFalse(compressed);
        assertEquals(0, countCompressionSkippedLogs());
    }

    @Test
    void handleCompression_addsMimeTypeProperty_whenCompressedPayloadHasNoMimeTypeProperty() throws EbMS3Exception {
        // given
        givenLegCompressesPayloads();
        PartInfo partInfo = partInfoWithContent("text/xml");
        when(partPropertyDictionaryService.findOrCreatePartProperty("CompressionType", "application/gzip", null)).thenReturn(partProperty(1L, "CompressionType", "application/gzip"));
        when(partPropertyDictionaryService.findOrCreatePartProperty("MimeType", "text/xml", null)).thenReturn(partProperty(2L, "MimeType", "text/xml"));

        // when
        boolean compressed = compressionService.handleCompression(MESSAGE_ID, partInfo, legConfiguration);

        // then
        assertTrue(compressed);
        assertTrue(partInfo.hasCompressionTypeProperty());
        assertEquals("text/xml", partInfo.getMimeProperty());
        assertEquals(2, partInfo.getPartPropertyRefs().size());
    }

    @Test
    void handleCompression_keepsMimeTypeProperty_whenCompressedPayloadHasMimeTypeProperty() throws EbMS3Exception {
        // given
        givenLegCompressesPayloads();
        PartInfo partInfo = partInfoWithContent("application/octet-stream");
        partInfo.addProperty(partProperty(2L, "MimeType", "text/xml"));
        when(partPropertyDictionaryService.findOrCreatePartProperty("CompressionType", "application/gzip", null)).thenReturn(partProperty(1L, "CompressionType", "application/gzip"));

        // when
        boolean compressed = compressionService.handleCompression(MESSAGE_ID, partInfo, legConfiguration);

        // then
        assertTrue(compressed);
        assertTrue(partInfo.hasCompressionTypeProperty());
        assertEquals("text/xml", partInfo.getMimeProperty());
        verify(partPropertyDictionaryService, never()).findOrCreatePartProperty(eq("MimeType"), anyString(), isNull());
    }

    @Test
    void handleDecompression_removesCompressionTypeAndMarksPayloadAsCompressed_whenNameHasOtherCase() throws EbMS3Exception {
        // given
        PartInfo partInfo = partInfoWithContent("text/xml");
        partInfo.addProperty(partProperty(1L, "compressiontype", "application/gzip"));
        partInfo.addProperty(partProperty(2L, "MimeType", "text/xml"));
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE)).thenReturn(false);

        // when
        compressionService.handleDecompression(receivedUserMessage(), List.of(partInfo), legConfiguration);

        // then
        assertTrue(partInfo.getCompressed());
        assertFalse(partInfo.hasCompressionTypeProperty());
        assertEquals("text/xml", partInfo.getMimeProperty());
        assertEquals(1, partInfo.getPartPropertyRefs().size());
    }

    private UserMessage receivedUserMessage() {
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(MESSAGE_ID);
        return userMessage;
    }

    private void givenLegCompressesPayloads() {
        when(legConfiguration.isCompressPayloads()).thenReturn(true);
        when(splitAndJoinConfigurationService.useSplitAndJoin(legConfiguration)).thenReturn(false);
        when(blacklist.getEntries()).thenReturn(List.of("image/jpeg"));
    }

    private PartInfo partInfoWithContent(String mime) {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref(HREF);
        partInfo.setMime(mime);
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource("<hello/>".getBytes(StandardCharsets.UTF_8), mime)));
        return partInfo;
    }

    private PartProperty partProperty(long entityId, String name, String value) {
        PartProperty partProperty = new PartProperty();
        partProperty.setEntityId(entityId);
        partProperty.setName(name);
        partProperty.setValue(value);
        return partProperty;
    }

    private void startCollectingCompressionServiceLogs() {
        compressionServiceLogger = (Logger) LoggerFactory.getLogger(CompressionService.class);
        originalLevel = compressionServiceLogger.getLevel();
        compressionServiceLogger.setLevel(Level.INFO);
        compressionServiceLogs = new ListAppender<>();
        compressionServiceLogs.start();
        compressionServiceLogger.addAppender(compressionServiceLogs);
    }

    private void assertCompressionSkippedLoggedOnce(String reason) {
        List<ILoggingEvent> compressionSkippedLogs = findCompressionSkippedLogs();
        assertEquals(1, compressionSkippedLogs.size());
        ILoggingEvent compressionSkippedLog = compressionSkippedLogs.get(0);
        assertEquals(Level.INFO, compressionSkippedLog.getLevel());
        assertTrue(compressionSkippedLog.getFormattedMessage().contains(reason), compressionSkippedLog.getFormattedMessage());
    }

    private long countCompressionSkippedLogs() {
        return findCompressionSkippedLogs().size();
    }

    private List<ILoggingEvent> findCompressionSkippedLogs() {
        return compressionServiceLogs.list.stream()
                .filter(loggingEvent -> loggingEvent.getFormattedMessage().contains(COMPRESSION_SKIPPED_LOG))
                .toList();
    }

    private PartInfo partInfoWithMimeType(String mimeType) {
        PartProperty mimeTypeProperty = new PartProperty();
        mimeTypeProperty.setName("MimeType");
        mimeTypeProperty.setValue(mimeType);
        Set<PartProperty> partProperties = new HashSet<>();
        partProperties.add(mimeTypeProperty);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref(HREF);
        partInfo.setMime(mimeType);
        partInfo.setPartProperties(partProperties);
        return partInfo;
    }
}
