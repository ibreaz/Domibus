package eu.domibus.core.payload.persistence;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.common.PayloadType;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.compression.CompressionService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import javax.crypto.Cipher;
import javax.crypto.NullCipher;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Ionut Breaz
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PayloadPersistenceImplTest {

    @InjectMocks
    private PayloadPersistenceImpl payloadPersistence;

    @Mock
    private BackendNotificationService backendNotificationService;

    @Mock
    private CompressionService compressionService;

    @Mock
    private PayloadPersistenceHelper payloadPersistenceHelper;

    @Mock
    private PayloadEncryptionService payloadEncryptionActive;

    @Mock
    private DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Mock
    private DomainService domainService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DomibusPropertyProviderImpl domibusPropertyProvider;

    @Mock
    private DomibusPayloadManagerSpi domibusPayloadManagerSpi;

    private final Domain domain = new Domain("default", "Default");

    @BeforeEach
    void setUp() {
        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
        when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(domibusPayloadManagerSpi);
    }

    @Test
    void storeOutgoingPayload_databaseStorage_uncompressed_unencrypted() throws IOException, EbMS3Exception {
        // Arrange
        String messageId = "msg-db-uncompressed";
        byte[] payloadData = "Hello World Domibus Payload Content for DB Storage".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream storageStream = new ByteArrayOutputStream();

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setEntityId(101L);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource(payloadData, "application/octet-stream")));

        LegConfiguration legConfiguration = new LegConfiguration();

        when(domibusPayloadManagerSpi.getIdentifier()).thenReturn("domibusDatabasePayloadManager");
        when(domibusPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(true);
        when(domibusPayloadManagerSpi.getStreamForStoringPayload(eq("default"), anyString())).thenReturn(storageStream);
        when(payloadEncryptionActive.isPayloadEncryptionActive(userMessage)).thenReturn(false);
        when(compressionService.handleCompression(messageId, partInfo, legConfiguration)).thenReturn(false);

        // Act
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.INLINE);

        // Assert
        Assertions.assertEquals(payloadData.length, partInfo.getLength());
        Assertions.assertEquals(Boolean.FALSE, partInfo.getEncrypted());
        Assertions.assertEquals("domibusDatabasePayloadManager", partInfo.getPayloadManagerSPI());
        Assertions.assertNull(partInfo.getFileName());
        Assertions.assertArrayEquals(payloadData, partInfo.getBinaryData());

        verify(payloadPersistenceHelper).validatePayloadSize(partInfo, false);
        verify(backendNotificationService).notifyPayloadSubmitted(eq(userMessage), isNull(), eq(partInfo), eq("defaultBackend"), isNull(), eq(eu.domibus.api.model.PayloadType.INLINE));
        verify(backendNotificationService).notifyPayloadProcessed(eq(userMessage), isNull(), eq(partInfo), eq("defaultBackend"), isNull(), eq(eu.domibus.api.model.PayloadType.INLINE));
    }

    @Test
    void storeOutgoingPayload_databaseStorage_withCompression() throws IOException, EbMS3Exception {
        // Arrange
        String messageId = "msg-db-compressed";
        byte[] payloadData = "Repeated compressible text content repeated compressible text content 1234567890".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream storageStream = new ByteArrayOutputStream();

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setEntityId(102L);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource(payloadData, "application/octet-stream")));

        LegConfiguration legConfiguration = new LegConfiguration();

        when(domibusPayloadManagerSpi.getIdentifier()).thenReturn("domibusDatabasePayloadManager");
        when(domibusPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(true);
        when(domibusPayloadManagerSpi.getStreamForStoringPayload(eq("default"), anyString())).thenReturn(storageStream);
        when(payloadEncryptionActive.isPayloadEncryptionActive(userMessage)).thenReturn(false);
        when(compressionService.handleCompression(messageId, partInfo, legConfiguration)).thenReturn(true);

        // Act
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.INLINE);

        // Assert
        Assertions.assertEquals(payloadData.length, partInfo.getLength());
        Assertions.assertEquals(Boolean.FALSE, partInfo.getEncrypted());
        Assertions.assertNull(partInfo.getFileName());
        Assertions.assertNotNull(partInfo.getBinaryData());

        // Verify that binaryData contains valid GZIP stream and decompresses back to original payload
        try (GZIPInputStream gzipInputStream = new GZIPInputStream(new ByteArrayInputStream(partInfo.getBinaryData()))) {
            byte[] decompressed = gzipInputStream.readAllBytes();
            Assertions.assertArrayEquals(payloadData, decompressed);
        }
    }

    @Test
    void storeOutgoingPayload_databaseStorage_withEncryption() throws IOException, EbMS3Exception {
        // Arrange
        String messageId = "msg-db-encrypted";
        byte[] payloadData = "Confidential payload content for encryption test".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream storageStream = new ByteArrayOutputStream();

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setEntityId(103L);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource(payloadData, "application/octet-stream")));

        LegConfiguration legConfiguration = new LegConfiguration();

        Cipher nullCipher = new NullCipher();
        when(domibusPayloadManagerSpi.getIdentifier()).thenReturn("domibusDatabasePayloadManager");
        when(domibusPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(true);
        when(domibusPayloadManagerSpi.getStreamForStoringPayload(eq("default"), anyString())).thenReturn(storageStream);
        when(payloadEncryptionActive.isPayloadEncryptionActive(userMessage)).thenReturn(true);
        when(payloadEncryptionActive.getEncryptCipherForPayload()).thenReturn(nullCipher);
        when(compressionService.handleCompression(messageId, partInfo, legConfiguration)).thenReturn(false);

        // Act
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.INLINE);

        // Assert
        Assertions.assertEquals(payloadData.length, partInfo.getLength());
        Assertions.assertEquals(Boolean.TRUE, partInfo.getEncrypted());
        Assertions.assertNull(partInfo.getFileName());
        Assertions.assertArrayEquals(payloadData, partInfo.getBinaryData());
    }

    @Test
    void storeOutgoingPayload_fileSystemStorage_uncompressed() throws IOException, EbMS3Exception {
        // Arrange
        String messageId = "msg-fs-uncompressed";
        byte[] payloadData = "Filesystem storage payload content test".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream storageStream = new ByteArrayOutputStream();

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setEntityId(104L);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource(payloadData, "application/octet-stream")));

        LegConfiguration legConfiguration = new LegConfiguration();

        when(domibusPayloadManagerSpi.getIdentifier()).thenReturn("domibusFSStoragePayloadManager");
        when(domibusPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(false);
        when(domibusPayloadManagerSpi.getStreamForStoringPayload(eq("default"), anyString())).thenReturn(storageStream);
        when(domibusPayloadManagerSpi.getAbsolutePayloadLocation(eq("default"), anyString())).thenReturn("/storage/domibus/payload.payload");
        when(payloadEncryptionActive.isPayloadEncryptionActive(userMessage)).thenReturn(false);
        when(compressionService.handleCompression(messageId, partInfo, legConfiguration)).thenReturn(false);

        // Act
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.INLINE);

        // Assert
        Assertions.assertEquals(payloadData.length, partInfo.getLength());
        Assertions.assertEquals(Boolean.FALSE, partInfo.getEncrypted());
        Assertions.assertEquals("domibusFSStoragePayloadManager", partInfo.getPayloadManagerSPI());
        Assertions.assertEquals("/storage/domibus/payload.payload", partInfo.getFileName());
        Assertions.assertNull(partInfo.getBinaryData());
        Assertions.assertArrayEquals(payloadData, storageStream.toByteArray());
    }

    @Test
    void storeOutgoingPayload_messageFragment_skipped() throws IOException, EbMS3Exception {
        // Arrange
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("msg-fragment-001");
        userMessage.setMessageFragment(true);

        PartInfo partInfo = new PartInfo();
        LegConfiguration legConfiguration = new LegConfiguration();

        // Act
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.INLINE);

        // Assert - no interaction with payload storage provider
        verify(domibusPayloadManagerSpi, never()).getStreamForStoringPayload(anyString(), anyString());
    }

    @Test
    void storeOutgoingPayload_manualUpload_notificationHandling() throws IOException, EbMS3Exception {
        // Arrange
        String messageId = "msg-manual-upload";
        byte[] payloadData = "Manual upload payload content".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream storageStream = new ByteArrayOutputStream();

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:manual");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource(payloadData, "application/octet-stream")));

        LegConfiguration legConfiguration = new LegConfiguration();

        when(domibusPayloadManagerSpi.getIdentifier()).thenReturn("domibusDatabasePayloadManager");
        when(domibusPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(true);
        when(domibusPayloadManagerSpi.getStreamForStoringPayload(eq("default"), anyString())).thenReturn(storageStream);
        when(payloadEncryptionActive.isPayloadEncryptionActive(userMessage)).thenReturn(false);
        when(compressionService.handleCompression(messageId, partInfo, legConfiguration)).thenReturn(false);

        // Act
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.MANUAL_UPLOAD);

        // Assert - for MANUAL_UPLOAD, notifyPayloadSubmitted is called, but notifyPayloadProcessed is deferred
        verify(backendNotificationService).notifyPayloadSubmitted(eq(userMessage), isNull(), eq(partInfo), eq("defaultBackend"), isNull(), eq(eu.domibus.api.model.PayloadType.MANUAL_UPLOAD));
        verify(backendNotificationService, never()).notifyPayloadProcessed(any(), any(), any(), any(), any(), any());
    }

    @Test
    void storeOutgoingPayload_setsCompressedFlagToTrue_whenPayloadIsCompressed() throws IOException, EbMS3Exception {
        // given
        UserMessage userMessage = userMessage("msg-compressed-flag");
        PartInfo partInfo = spy(partInfoWithContent());
        LegConfiguration legConfiguration = new LegConfiguration();
        givenPayloadsStoredInDatabase(userMessage);
        when(compressionService.handleCompression("msg-compressed-flag", partInfo, legConfiguration)).thenReturn(true);

        // when
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.INLINE);

        // then
        verify(partInfo).setCompressed(true);
        Assertions.assertTrue(partInfo.getCompressed());
    }

    @Test
    void storeOutgoingPayload_setsCompressedFlagToFalse_whenPayloadIsNotCompressed() throws IOException, EbMS3Exception {
        // given
        UserMessage userMessage = userMessage("msg-not-compressed-flag");
        PartInfo partInfo = spy(partInfoWithContent());
        LegConfiguration legConfiguration = new LegConfiguration();
        givenPayloadsStoredInDatabase(userMessage);
        when(compressionService.handleCompression("msg-not-compressed-flag", partInfo, legConfiguration)).thenReturn(false);

        // when
        payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, "defaultBackend", PayloadType.INLINE);

        // then
        verify(partInfo).setCompressed(false);
        verify(partInfo, never()).setCompressed(true);
    }

    private UserMessage userMessage(String messageId) {
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        return userMessage;
    }

    private PartInfo partInfoWithContent() {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource("payload".getBytes(StandardCharsets.UTF_8), "text/xml")));
        return partInfo;
    }

    private void givenPayloadsStoredInDatabase(UserMessage userMessage) {
        when(domibusPayloadManagerSpi.getIdentifier()).thenReturn("domibusDatabasePayloadManager");
        when(domibusPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(true);
        when(domibusPayloadManagerSpi.getStreamForStoringPayload(eq("default"), anyString())).thenReturn(new ByteArrayOutputStream());
        when(payloadEncryptionActive.isPayloadEncryptionActive(userMessage)).thenReturn(false);
    }
}
