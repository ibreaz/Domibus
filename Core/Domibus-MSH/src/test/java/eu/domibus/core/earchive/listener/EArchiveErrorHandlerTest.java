package eu.domibus.core.earchive.listener;

import eu.domibus.api.earchive.EArchiveBatchStatus;
import eu.domibus.api.earchive.EArchiveBatchEntity;
import eu.domibus.core.earchive.EArchivingDefaultService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class EArchiveErrorHandlerTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(EArchiveErrorHandlerTest.class);

    @InjectMocks
    private EArchiveErrorHandler eArchiveErrorHandler;

    @Mock
    private EArchivingDefaultService eArchivingDefaultService;

    private final long entityId = 1L;

    @Test
    void handleError_ok(@Mock EArchiveBatchEntity eArchiveBatch) {
        when(eArchivingDefaultService.getEArchiveBatch(entityId, false)).thenReturn(eArchiveBatch);
        EArchiveException error = new EArchiveException("batchGuid", entityId, EArchiveBatchStatus.EXPORTED, new RuntimeException("ERROR"));
        eArchiveErrorHandler.handleError(error);
        verify(eArchivingDefaultService).setStatus(eArchiveBatch, EArchiveBatchStatus.FAILED, error.getMessage(), DomibusMessageCode.BUS_ARCHIVE_BATCH_EXPORT_FAILED.getCode());
        verify(eArchivingDefaultService).sendToNotificationQueue(eArchiveBatch, EArchiveBatchStatus.FAILED);
        verify(eArchiveBatch).getBatchId();
        verify(eArchiveBatch).getEArchiveBatchStatus();

    }
}
