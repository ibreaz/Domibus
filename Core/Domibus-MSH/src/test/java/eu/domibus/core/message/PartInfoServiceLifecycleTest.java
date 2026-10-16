package eu.domibus.core.message;

import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.FileServiceUtil;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.payload.PayloadFailureMessageResolver;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.PayloadPersistence;
import eu.domibus.core.payload.persistence.PayloadStorageExceptionMapper;
import eu.domibus.core.payload.persistence.PayloadPersistenceHelper;
import eu.domibus.core.plugin.handler.BackendMessageValidator;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PartInfoServiceLifecycleTest {

    private PartInfoLifecycleFixture fixture;

    @BeforeEach
    void setup() {
        PartInfoDao partInfoDao = Mockito.mock(PartInfoDao.class);
        PartInfoServiceImpl partInfoService = new PartInfoServiceImpl(
                partInfoDao,
                Mockito.mock(DomainContextProvider.class),
                Mockito.mock(DomibusPropertyProvider.class),
                Mockito.mock(DomibusPayloadManagerSpiProviderImpl.class),
                Mockito.mock(PayloadPersistenceHelper.class),
                Mockito.mock(PModeProvider.class),
                Mockito.mock(BackendMessageValidator.class),
                Mockito.mock(BackendNotificationService.class),
                Mockito.mock(UserMessageLogDao.class),
                Mockito.mock(PayloadPersistence.class),
                Mockito.mock(UserMessageLogDefaultService.class),
                Mockito.mock(ErrorLogService.class),
                Mockito.mock(PartInfoNotificationHelper.class),
                Mockito.mock(UserMessageValidatorSpiService.class),
                Mockito.mock(XMLUtil.class),
                Mockito.mock(FileServiceUtil.class),
                new PayloadFailureMessageResolver(),
                Mockito.mock(PayloadStorageExceptionMapper.class),
                Mockito.mock(PayloadEncryptionService.class)
        );
        fixture = new PartInfoLifecycleFixture(partInfoService, partInfoDao);
        reset(fixture.partInfoDao);
    }

    static class PartInfoLifecycleFixture {
        private final PartInfoServiceImpl partInfoService;
        private final PartInfoDao partInfoDao;

        PartInfoLifecycleFixture(PartInfoServiceImpl partInfoService, PartInfoDao partInfoDao) {
            this.partInfoService = partInfoService;
            this.partInfoDao = partInfoDao;
        }
    }

    @Test
    void fileReferenceProgressiveFlow_positive() {
        PartInfo partInfo = new PartInfo();
        partInfo.setEntityId(1001L);

        when(fixture.partInfoDao.findPartInfoByUserMessageEntityIdAndCid(101L, "cid:file-ref-positive")).thenReturn(partInfo);
        when(fixture.partInfoDao.updatePayloadStorageFields(any(PartInfo.class))).thenReturn(true);

        fixture.partInfoService.updatePayloadProcessingState(101L, "file-ref-positive", PayloadType.REFERENCE, PayloadProcessingState.NOT_STARTED, null);
        Assertions.assertEquals(PayloadType.REFERENCE, partInfo.getType());
        Assertions.assertEquals(PayloadProcessingState.NOT_STARTED, partInfo.getProcessingState());
        Assertions.assertEquals("Waiting for file-reference processing", partInfo.getProcessingDetail());

        fixture.partInfoService.updatePayloadProcessingState(101L, "file-ref-positive", PayloadType.REFERENCE, PayloadProcessingState.IN_PROGRESS, null);
        Assertions.assertEquals(PayloadProcessingState.IN_PROGRESS, partInfo.getProcessingState());
        Assertions.assertEquals("File reference download started", partInfo.getProcessingDetail());

        fixture.partInfoService.updatePayloadProcessingState(101L, "file-ref-positive", PayloadType.REFERENCE, PayloadProcessingState.COMPLETED, null);
        Assertions.assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        Assertions.assertEquals("Payload processed successfully", partInfo.getProcessingDetail());

        verify(fixture.partInfoDao, atLeastOnce()).findPartInfoByUserMessageEntityIdAndCid(eq(101L), eq("cid:file-ref-positive"));
    }

    @Test
    void fileReferenceProgressiveFlow_negative() {
        PartInfo partInfo = new PartInfo();
        partInfo.setEntityId(1002L);

        when(fixture.partInfoDao.findPartInfoByUserMessageEntityIdAndCid(102L, "cid:file-ref-negative")).thenReturn(partInfo);
        when(fixture.partInfoDao.updatePayloadStorageFields(any(PartInfo.class))).thenReturn(true);

        fixture.partInfoService.updatePayloadProcessingState(102L, "file-ref-negative", PayloadType.REFERENCE, PayloadProcessingState.NOT_STARTED, null);
        fixture.partInfoService.updatePayloadProcessingState(102L, "file-ref-negative", PayloadType.REFERENCE, PayloadProcessingState.IN_PROGRESS, null);
        fixture.partInfoService.updatePayloadProcessingState(102L, "file-ref-negative", PayloadType.REFERENCE, PayloadProcessingState.FAILED, "Reference download failed");

        Assertions.assertEquals(PayloadType.REFERENCE, partInfo.getType());
        Assertions.assertEquals(PayloadProcessingState.FAILED, partInfo.getProcessingState());
        Assertions.assertEquals("Reference download failed", partInfo.getProcessingDetail());
    }

    @Test
    void manualUploadProgressiveFlow_positiveAndNegative() {
        PartInfo partInfo = new PartInfo();
        partInfo.setEntityId(1003L);

        when(fixture.partInfoDao.findPartInfoByUserMessageEntityIdAndCid(103L, "cid:manual-upload")).thenReturn(partInfo);
        when(fixture.partInfoDao.updatePayloadStorageFields(any(PartInfo.class))).thenReturn(true);

        fixture.partInfoService.updatePayloadProcessingState(103L, "manual-upload", PayloadType.MANUAL_UPLOAD, PayloadProcessingState.NOT_STARTED, null);
        Assertions.assertEquals("Waiting for attachment upload", partInfo.getProcessingDetail());

        fixture.partInfoService.updatePayloadProcessingState(103L, "manual-upload", PayloadType.MANUAL_UPLOAD, PayloadProcessingState.IN_PROGRESS, null);
        Assertions.assertEquals("Attachment upload in progress", partInfo.getProcessingDetail());

        fixture.partInfoService.updatePayloadProcessingState(103L, "manual-upload", PayloadType.MANUAL_UPLOAD, PayloadProcessingState.COMPLETED, null);
        Assertions.assertEquals(PayloadProcessingState.COMPLETED, partInfo.getProcessingState());
        Assertions.assertEquals("Payload processed successfully", partInfo.getProcessingDetail());

        fixture.partInfoService.updatePayloadProcessingState(103L, "manual-upload", PayloadType.MANUAL_UPLOAD, PayloadProcessingState.FAILED, "Manual upload failed");
        Assertions.assertEquals(PayloadProcessingState.FAILED, partInfo.getProcessingState());
        Assertions.assertEquals("Manual upload failed", partInfo.getProcessingDetail());
    }
}