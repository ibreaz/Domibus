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
import eu.domibus.core.spi.util.DeleteFolderResult;
import org.hamcrest.CoreMatchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
