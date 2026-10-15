package eu.domibus.core.message;

import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.DatabasePartition;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartInfoDto;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PayloadProcessingSupport;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.DomibusPayloadException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.FileServiceUtil;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.payload.PayloadFailureMessageResolver;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.FileSystemPayloadManagerSpi;
import eu.domibus.core.payload.persistence.PayloadPersistence;
import eu.domibus.core.payload.persistence.PayloadPersistenceHelper;
import eu.domibus.core.payload.persistence.PayloadStorageExceptionMapper;
import eu.domibus.core.plugin.handler.BackendMessageValidator;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.core.spi.util.DeleteFolderResult;
import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import org.apache.commons.io.IOUtils;
import org.hamcrest.CoreMatchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import static eu.domibus.api.multitenancy.DomainService.DEFAULT_DOMAIN;
import static java.util.Arrays.asList;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("ResultOfMethodCallIgnored")
class PartInfoServiceImplTest {

    @Mock
    private DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;
    @Mock
    private DomainContextProvider domainContextProvider;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private PartInfoDao partInfoDao;
    @Mock
    private PayloadPersistenceHelper payloadPersistenceHelper;
    @Mock
    private PModeProvider pModeProvider;
    @Mock
    private BackendMessageValidator backendMessageValidator;
    @Mock
    private BackendNotificationService backendNotificationService;
    @Mock
    private UserMessageLogDao userMessageLogDao;
    @Mock
    private PayloadPersistence payloadPersistence;
    @Mock
    private UserMessageLogDefaultService userMessageLogDefaultService;
    @Mock
    private ErrorLogService errorLogService;
    @Mock
    private PartInfoNotificationHelper partInfoNotificationHelper;
    @Mock
    private UserMessageValidatorSpiService userMessageValidatorSpiService;
    @Mock
    private XMLUtil xmlUtil;
    @Mock
    private FileServiceUtil fileServiceUtil;
    @Mock
    private PayloadStorageExceptionMapper payloadStorageExceptionMapper;

    private PartInfoServiceImpl partInfoService;

    private static final String ORIGINAL_CONTENT = "<payload>original</payload>";

    @BeforeEach
    void setup() {
        partInfoService = spy(new PartInfoServiceImpl(
                partInfoDao,
                domainContextProvider,
                domibusPropertyProvider,
                domibusPayloadManagerSpiProvider,
                payloadPersistenceHelper,
                pModeProvider,
                backendMessageValidator,
                backendNotificationService,
                userMessageLogDao,
                payloadPersistence,
                userMessageLogDefaultService,
                errorLogService,
                partInfoNotificationHelper,
                userMessageValidatorSpiService,
                xmlUtil,
                fileServiceUtil,
                new PayloadFailureMessageResolver(),
                payloadStorageExceptionMapper));
    }

    @Test
    void getPayloadFolder() {
        long databasePartitionHighValue = 717316581557796723L;
        when(payloadPersistenceHelper.getPayloadFolder(databasePartitionHighValue)).thenReturn("2025/06/02/09/payload");

        assertThat(partInfoService.getPayloadFolder(databasePartitionHighValue), CoreMatchers.containsString("2025/06/02/09/"));
    }

    @Test
    void clearPayloadData_empty() {
        when(partInfoDao.findPartInfo(1L)).thenReturn(new ArrayList<>());

        partInfoService.clearPayloadData(1L);

        verify(partInfoDao).findPartInfo(1L);
        verify(partInfoService, never()).clearDatabasePayloads(anyList());
        verify(partInfoService, never()).clearFileSystemPayloads(anyList());
    }

    @Test
    void test_deleteAllPayloadFromFileSystem_skipped() {
        FileSystemPayloadManagerSpi fileSystemPayloadManagerSpi = mock(FileSystemPayloadManagerSpi.class);
        when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(fileSystemPayloadManagerSpi);
        when(fileSystemPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(true);

        partInfoService.deleteAllPayloadFromFileSystem(List.of(new DatabasePartition("P123", 230701090000000000L)));

        verify(fileSystemPayloadManagerSpi, never()).deleteFolder(anyString(), anyString());
    }

    @Test
    void test_deleteAllPayloadFromFileSystem_ok() {
        FileSystemPayloadManagerSpi fileSystemPayloadManagerSpi = mock(FileSystemPayloadManagerSpi.class);
        DatabasePartition p123 = new DatabasePartition("P123", 689850600652800000L);
        DeleteFolderResult deleteFolderResult = new DeleteFolderResult();
        deleteFolderResult.setResult(DeleteFolderResult.Result.OK);

        when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(fileSystemPayloadManagerSpi);
        when(fileSystemPayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(false);
        when(payloadPersistenceHelper.getPayloadFolder(p123.getHighValue())).thenReturn("2025/03/18/14/");
        when(domainContextProvider.getCurrentDomain()).thenReturn(DEFAULT_DOMAIN);
        when(fileSystemPayloadManagerSpi.deleteFolder(DEFAULT_DOMAIN.getCode(), "2025/03/18/14/")).thenReturn(deleteFolderResult);

        partInfoService.deleteAllPayloadFromFileSystem(List.of(p123));

        verify(fileSystemPayloadManagerSpi).deleteFolder(DEFAULT_DOMAIN.getCode(), "2025/03/18/14/");
    }

    @Test
    void clearPayloadData_find2() {
        PartInfoDto partInfo1 = mock(PartInfoDto.class);
        PartInfoDto partInfo2 = mock(PartInfoDto.class);
        List<PartInfoDto> partInfos = asList(partInfo1, partInfo2);
        when(partInfoDao.findPartInfo(1L)).thenReturn(partInfos);
        doNothing().when(partInfoService).clearDatabasePayloads(partInfos);
        doNothing().when(partInfoService).clearFileSystemPayloads(partInfos);

        partInfoService.clearPayloadData(1L);

        verify(partInfoService).clearDatabasePayloads(partInfos);
        verify(partInfoService).clearFileSystemPayloads(partInfos);
    }

    @Test
    void testScheduleSourceMessagePayloads() {
        PartInfo partInfo = new PartInfo();
        partInfo.setLength(20 * PartInfoServiceImpl.BYTES_IN_MB);
        when(domibusPropertyProvider.getLongProperty(PartInfoServiceImpl.PROPERTY_PAYLOADS_SCHEDULE_THRESHOLD)).thenReturn(15L);

        boolean scheduleSourceMessagePayloads = partInfoService.scheduleSourceMessagePayloads(List.of(partInfo));

        Assertions.assertTrue(scheduleSourceMessagePayloads);
    }

    @Test
    void testScheduleSourceMessagePayloads_noParts() {
        boolean scheduleSourceMessagePayloads = partInfoService.scheduleSourceMessagePayloads(null);

        Assertions.assertFalse(scheduleSourceMessagePayloads);
    }

    @Test
    void testCheckCharset_HappyFlow() throws EbMS3Exception {
        UserMessage userMessage = new UserMessage();
        PartInfo partInfo = getPartInfo("MimeType", "text/xml");

        partInfoService.checkPartInfoCharset(userMessage, Collections.singletonList(partInfo));
    }

    @Test
    void testCheckCharset_InvalidCharset() {
        UserMessage userMessage = new UserMessage();
        PartInfo partInfo = getPartInfo("CharacterSet", "!#InvalidCharSet");

        EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                () -> partInfoService.checkPartInfoCharset(userMessage, Collections.singletonList(partInfo)));

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, exception.getEbMS3ErrorCode());
    }

    @Test
    void areAllPayloadsUploaded_returnsFalse_forExternalReferencePlaceholder() {
        when(partInfoDao.countMissingContentByUserMessageEntityId(1L)).thenReturn(1L);

        boolean uploaded = partInfoService.areAllPayloadsUploaded(1L);

        Assertions.assertFalse(uploaded);
    }

    @Test
    void areAllPayloadsUploaded_returnsFalse_whenOnePayloadStillMissing() {
        when(partInfoDao.countMissingContentByUserMessageEntityId(2L)).thenReturn(1L);

        boolean uploaded = partInfoService.areAllPayloadsUploaded(2L);

        Assertions.assertFalse(uploaded);
    }

    @Test
    void areAllPayloadsUploaded_returnsTrue_whenAllPayloadsHaveContent() {
        when(partInfoDao.countMissingContentByUserMessageEntityId(3L)).thenReturn(0L);

        boolean uploaded = partInfoService.areAllPayloadsUploaded(3L);

        Assertions.assertTrue(uploaded);
    }

    @Test
    void hasMissingContent_returnsTrue_forDeferredPayload_whenNotStarted() {
        PartInfo partInfo = new PartInfo();
        partInfo.setType(PayloadType.MANUAL_UPLOAD);
        partInfo.setProcessingState(PayloadProcessingState.NOT_STARTED);

        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));
    }

    @Test
    void hasMissingContent_returnsTrue_forInlinePayload_whenStateMissing() {
        PartInfo partInfo = new PartInfo();
        partInfo.setType(PayloadType.INLINE);
        partInfo.setProcessingState(null);
        partInfo.setLength(-1);

        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));
    }

    @Test
    void hasMissingContent_returnsFalse_forDeferredPayload_whenSucceeded() {
        PartInfo partInfo = new PartInfo();
        partInfo.setType(PayloadType.REFERENCE);
        partInfo.setProcessingState(PayloadProcessingState.COMPLETED);
        partInfo.setLength(-1);

        Assertions.assertFalse(partInfoService.hasMissingContent(partInfo));
    }

    @Test
    void hasMissingContent_returnsTrue_whenStateMissing_forNonInlinePayload() {
        PartInfo partInfo = new PartInfo();
        partInfo.setType(PayloadType.MANUAL_UPLOAD);
        partInfo.setProcessingState(null);
        partInfo.setLength(123);

        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));
    }

    @Test
    void payloadLifecycleProgressiveFlow_fileReference_positiveAndNegative() {
        PartInfo partInfo = new PartInfo();

        PayloadProcessingSupport.apply(partInfo, PayloadType.REFERENCE, PayloadProcessingState.NOT_STARTED);
        Assertions.assertEquals(PayloadType.REFERENCE, partInfo.getType());
        Assertions.assertEquals(PayloadProcessingState.NOT_STARTED, partInfo.getProcessingState());
        Assertions.assertEquals("Waiting for file-reference processing", partInfo.getProcessingDetail());
        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));

        PayloadProcessingSupport.apply(partInfo, PayloadType.REFERENCE, PayloadProcessingState.IN_PROGRESS);
        Assertions.assertEquals(PayloadProcessingState.IN_PROGRESS, partInfo.getProcessingState());
        Assertions.assertEquals("File reference download started", partInfo.getProcessingDetail());
        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));

        PayloadProcessingSupport.apply(partInfo, PayloadType.REFERENCE, PayloadProcessingState.COMPLETED);
        Assertions.assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        Assertions.assertEquals("Payload processed successfully", partInfo.getProcessingDetail());
        Assertions.assertFalse(partInfoService.hasMissingContent(partInfo));

        PayloadProcessingSupport.apply(partInfo, PayloadType.REFERENCE, PayloadProcessingState.FAILED, "Reference download failed");
        Assertions.assertEquals(PayloadProcessingState.FAILED, partInfo.getProcessingState());
        Assertions.assertEquals("Reference download failed", partInfo.getProcessingDetail());
        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));
    }

    @Test
    void payloadLifecycleProgressiveFlow_manualUpload_positiveAndNegative() {
        PartInfo partInfo = new PartInfo();

        PayloadProcessingSupport.apply(partInfo, PayloadType.MANUAL_UPLOAD, PayloadProcessingState.NOT_STARTED);
        Assertions.assertEquals(PayloadType.MANUAL_UPLOAD, partInfo.getType());
        Assertions.assertEquals(PayloadProcessingState.NOT_STARTED, partInfo.getProcessingState());
        Assertions.assertEquals("Waiting for attachment upload", partInfo.getProcessingDetail());
        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));

        PayloadProcessingSupport.apply(partInfo, PayloadType.MANUAL_UPLOAD, PayloadProcessingState.IN_PROGRESS);
        Assertions.assertEquals(PayloadProcessingState.IN_PROGRESS, partInfo.getProcessingState());
        Assertions.assertEquals("Attachment upload in progress", partInfo.getProcessingDetail());
        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));

        PayloadProcessingSupport.apply(partInfo, PayloadType.MANUAL_UPLOAD, PayloadProcessingState.COMPLETED);
        Assertions.assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        Assertions.assertEquals("Payload processed successfully", partInfo.getProcessingDetail());
        Assertions.assertFalse(partInfoService.hasMissingContent(partInfo));

        PayloadProcessingSupport.apply(partInfo, PayloadType.MANUAL_UPLOAD, PayloadProcessingState.FAILED, "Manual upload failed");
        Assertions.assertEquals(PayloadProcessingState.FAILED, partInfo.getProcessingState());
        Assertions.assertEquals("Manual upload failed", partInfo.getProcessingDetail());
        Assertions.assertTrue(partInfoService.hasMissingContent(partInfo));
    }

    @Test
    void getClearPayloadInputStream_returnsStoredContent_whenPayloadIsNotSentCompressed() throws IOException {
        // given
        PartInfo partInfo = partInfoWithStoredContent(ORIGINAL_CONTENT.getBytes(StandardCharsets.UTF_8));

        // when
        InputStream result = partInfoService.getClearPayloadInputStream(partInfo);

        // then
        Assertions.assertEquals(ORIGINAL_CONTENT, IOUtils.toString(result, StandardCharsets.UTF_8));
    }

    @Test
    void getClearPayloadInputStream_returnsDecompressedContent_whenPayloadIsSentCompressed() throws IOException {
        // given
        PartInfo partInfo = partInfoWithStoredContent(gzip(ORIGINAL_CONTENT));
        partInfo.setPartProperties(propertiesOf(partProperty("CompressionType", "application/gzip")));

        // when
        InputStream result = partInfoService.getClearPayloadInputStream(partInfo);

        // then
        Assertions.assertEquals(ORIGINAL_CONTENT, IOUtils.toString(result, StandardCharsets.UTF_8));
    }

    @Test
    void getClearPayloadInputStream_throwsDomibusPayloadException_whenDataHandlerIsMissing() {
        // given
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");

        // when
        DomibusPayloadException exception = assertThrows(DomibusPayloadException.class, () -> partInfoService.getClearPayloadInputStream(partInfo));

        // then
        assertThat(exception.getMessage(), CoreMatchers.containsString("cid:message"));
    }

    @Test
    void getClearPayloadInputStream_throwsDomibusPayloadException_whenStoredContentCannotBeRead() throws IOException {
        // given
        DataHandler dataHandler = mock(DataHandler.class);
        when(dataHandler.getInputStream()).thenThrow(new IOException("read failure"));
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(dataHandler);

        // when
        DomibusPayloadException exception = assertThrows(DomibusPayloadException.class, () -> partInfoService.getClearPayloadInputStream(partInfo));

        // then
        assertThat(exception.getMessage(), CoreMatchers.containsString("cid:message"));
        Assertions.assertInstanceOf(IOException.class, exception.getCause());
    }

    @Test
    void getClearPayloadInputStream_throwsDomibusPayloadExceptionAndClosesStoredStream_whenSentCompressedContentIsNotGzip() throws IOException {
        // given
        InputStream storedInputStream = spy(new ByteArrayInputStream(ORIGINAL_CONTENT.getBytes(StandardCharsets.UTF_8)));
        DataHandler dataHandler = mock(DataHandler.class);
        when(dataHandler.getInputStream()).thenReturn(storedInputStream);
        PartInfo partInfo = new PartInfo();
        partInfo.setPayloadDatahandler(dataHandler);
        partInfo.setPartProperties(propertiesOf(partProperty("CompressionType", "application/gzip")));

        // when
        assertThrows(DomibusPayloadException.class, () -> partInfoService.getClearPayloadInputStream(partInfo));

        // then
        verify(storedInputStream).close();
    }

    @Test
    void getClearMimeType_returnsPartInfoMime_whenPayloadIsNotSentCompressed() {
        // given
        PartInfo partInfo = new PartInfo();
        partInfo.setMime("text/xml");
        partInfo.setPartProperties(propertiesOf(partProperty("MimeType", "text/plain")));

        // when
        String result = partInfoService.getClearMimeType(partInfo);

        // then
        Assertions.assertEquals("text/xml", result);
    }

    @Test
    void getClearMimeType_returnsMimeTypeProperty_whenPayloadIsSentCompressed() {
        // given
        PartInfo partInfo = new PartInfo();
        partInfo.setMime("application/gzip");
        partInfo.setPartProperties(propertiesOf(
                partProperty("CompressionType", "application/gzip"),
                partProperty("MimeType", "text/xml")));

        // when
        String result = partInfoService.getClearMimeType(partInfo);

        // then
        Assertions.assertEquals("text/xml", result);
    }

    @Test
    void getClearMimeType_returnsOctetStream_whenSentCompressedWithoutMimeTypeProperty() {
        // given
        PartInfo partInfo = new PartInfo();
        partInfo.setMime("application/gzip");
        partInfo.setPartProperties(propertiesOf(partProperty("CompressionType", "application/gzip")));

        // when
        String result = partInfoService.getClearMimeType(partInfo);

        // then
        Assertions.assertEquals("application/octet-stream", result);
    }

    @Test
    void getClearMimeType_returnsOctetStream_whenSentCompressedWithBlankMimeTypeProperty() {
        // given
        PartInfo partInfo = new PartInfo();
        partInfo.setMime("application/gzip");
        partInfo.setPartProperties(propertiesOf(
                partProperty("CompressionType", "application/gzip"),
                partProperty("MimeType", " ")));

        // when
        String result = partInfoService.getClearMimeType(partInfo);

        // then
        Assertions.assertEquals("application/octet-stream", result);
    }

    @Test
    void loadBinaryData_keepsGzipContent_whenPayloadIsSentCompressedWithoutCompressedFlag() throws IOException {
        // given
        PartInfo partInfo = partInfoStoredInDatabase(gzip(ORIGINAL_CONTENT));
        partInfo.setCompressed(false);
        partInfo.setPartProperties(propertiesOf(partProperty("CompressionType", "application/gzip")));

        // when
        partInfoService.loadBinaryData(partInfo);

        // then
        Assertions.assertArrayEquals(gzip(ORIGINAL_CONTENT), IOUtils.toByteArray(partInfo.getPayloadDatahandler().getInputStream()));
    }

    @Test
    void loadBinaryData_keepsGzipContent_whenPayloadIsSentCompressedWithCompressedFlag() throws IOException {
        // given
        PartInfo partInfo = partInfoStoredInDatabase(gzip(ORIGINAL_CONTENT));
        partInfo.setCompressed(true);
        partInfo.setPartProperties(propertiesOf(partProperty("CompressionType", "application/gzip")));

        // when
        partInfoService.loadBinaryData(partInfo);

        // then
        Assertions.assertArrayEquals(gzip(ORIGINAL_CONTENT), IOUtils.toByteArray(partInfo.getPayloadDatahandler().getInputStream()));
    }

    @Test
    void loadBinaryData_decompressesContent_whenPayloadIsReceivedCompressed() throws IOException {
        // given
        PartInfo partInfo = partInfoStoredInDatabase(gzip(ORIGINAL_CONTENT));
        partInfo.setCompressed(true);
        partInfo.setPartProperties(propertiesOf(partProperty("MimeType", "text/xml")));

        // when
        partInfoService.loadBinaryData(partInfo);

        // then
        Assertions.assertEquals(ORIGINAL_CONTENT, IOUtils.toString(partInfo.getPayloadDatahandler().getInputStream(), StandardCharsets.UTF_8));
    }

    private PartInfo partInfoStoredInDatabase(byte[] storedContent) {
        DomibusPayloadManagerSpi databasePayloadManagerSpi = mock(DomibusPayloadManagerSpi.class);
        when(databasePayloadManagerSpi.arePayloadsStoredInDomibusDatabase()).thenReturn(true);
        when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpi("database")).thenReturn(databasePayloadManagerSpi);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setMime("text/xml");
        partInfo.setEncrypted(false);
        partInfo.setPayloadManagerSPI("database");
        partInfo.setBinaryData(storedContent);
        return partInfo;
    }

    private PartInfo partInfoWithStoredContent(byte[] storedContent) {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource(storedContent, "application/octet-stream")));
        return partInfo;
    }

    private Set<PartProperty> propertiesOf(PartProperty... partProperties) {
        return new HashSet<>(asList(partProperties));
    }

    private PartProperty partProperty(String name, String value) {
        PartProperty partProperty = new PartProperty();
        partProperty.setName(name);
        partProperty.setValue(value);
        return partProperty;
    }

    private byte[] gzip(String content) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        try (GZIPOutputStream gzipOutputStream = new GZIPOutputStream(byteArrayOutputStream)) {
            gzipOutputStream.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return byteArrayOutputStream.toByteArray();
    }

    private PartInfo getPartInfo(String name, String value) {
        return getPartInfo(name, value, null);
    }

    private PartInfo getPartInfo(String name, String value, String href) {
        PartInfo partInfo = new PartInfo();
        Set<PartProperty> partProperties = new HashSet<>();
        PartProperty partProperty = new PartProperty();
        partProperty.setName(name);
        partProperty.setValue(value);
        partProperties.add(partProperty);
        partInfo.setPartProperties(partProperties);
        partInfo.setHref(href);
        return partInfo;
    }
}
