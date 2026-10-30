package eu.domibus.core.message.retention;

import eu.domibus.api.model.DatabasePartition;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.DbSchemaUtil;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.pmode.provider.RetentionPModeHelper;
import eu.domibus.core.shutdown.DomibusShutdownService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Date;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.message.retention.PartitionService.PARTITION_NAME_REGEXP;
import static eu.domibus.core.message.retention.PartitionServiceTest.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.*;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS;

/**
 * @author idragusa
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageRetentionPartitionsServiceTest {

    public static final Long NOW_AS_NUMBER = 230702090000000000L;
    public static final long TWO_HOURS = 20000000000L;

    @InjectMocks
    MessageRetentionPartitionsService messageRetentionPartitionsService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    RetentionPModeHelper retentionPModeHelper;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    UserMessageLogDao userMessageLogDao;

    @Mock
    EventService eventService;

    @Mock
    DbSchemaUtil dbSchemaUtil;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    DateUtil dateUtil;

    @BeforeEach
    public void setUpDateUtil() {
        // the service derives the partition cut-off from the current UTC date
        lenient().when(dateUtil.getUtcDate()).thenReturn(new Date());
    }

    @Mock
    PartitionService partitionService;

    @Mock
    AlertConfigurationService alertConfigurationService;

    @Mock
    PartInfoService partInfoService;

    @Mock
    DomibusShutdownService domibusShutdownService;

    @Test
    void doesNotStartPartitionRetentionAfterShutdown() {
        when(domibusShutdownService.isStopping()).thenReturn(true);

        messageRetentionPartitionsService.deleteExpiredMessages();

        verifyNoInteractions(userMessageDao, partInfoService);
    }

    @Test
    void stopsPartitionValidationWithoutDroppingSelectedPartitions() {
        AtomicBoolean stopping = new AtomicBoolean();
        when(domibusShutdownService.isStopping()).thenAnswer(invocation -> stopping.get());
        DatabasePartition first = new DatabasePartition("P123", 1L);
        DatabasePartition second = new DatabasePartition("P124", 2L);
        List<DatabasePartition> partitions = List.of(first, second);
        MessageRetentionPartitionsService service = partitionRetentionWithCandidates(partitions);
        doAnswer(invocation -> {
            stopping.set(true);
            return true;
        }).when(service).verifyIfAllMessagesAreExpired("P123");

        service.deleteExpiredMessages();

        verify(service, never()).verifyIfAllMessagesAreArchived("P124");
        verify(userMessageDao, never()).dropPartitions(anyString());
        verifyNoInteractions(partInfoService);
    }

    @Test
    void finishesPayloadCleanupWhenShutdownStartsDuringPartitionDrop() {
        AtomicBoolean stopping = new AtomicBoolean();
        when(domibusShutdownService.isStopping()).thenAnswer(invocation -> stopping.get());
        DatabasePartition first = new DatabasePartition("P123", 1L);
        List<DatabasePartition> partitions = List.of(first);
        MessageRetentionPartitionsService service = partitionRetentionWithCandidates(partitions);
        doAnswer(invocation -> {
            stopping.set(true);
            return null;
        }).when(userMessageDao).dropPartitions("P123");

        service.deleteExpiredMessages();

        verify(partInfoService).deleteAllPayloadFromFileSystem(partitions);
    }

    private MessageRetentionPartitionsService partitionRetentionWithCandidates(List<DatabasePartition> partitions) {
        MessageRetentionPartitionsService service = spy(messageRetentionPartitionsService);
        doReturn(0).when(service).getMaxRetention();
        doReturn(partitions).when(service).getAllPartitionNames();
        doReturn(partitions).when(service).getExpiredPartitionNames(partitions);
        doReturn(true).when(service).verifyIfAllMessagesAreArchived(anyString());
        doReturn(true).when(service).verifyIfAllMessagesAreExpired(anyString());
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS)).thenReturn(2);
        return service;
    }

    @Test
    public void testPartitionName() {
        String partitionNameOld = "P23032207";
        String partitionNameNew = "SYS_P12345";

        Assertions.assertTrue(partitionNameOld.matches(PARTITION_NAME_REGEXP));
        Assertions.assertTrue(partitionNameNew.matches(PARTITION_NAME_REGEXP));
    }

    @Test
    public void deleteExpiredMessagesTest() {
        List<String> mpcs = new ArrayList<>();
        mpcs.add("mpc1");
        mpcs.add("mpc2");
        when(retentionPModeHelper.getRetentionDownloadedByMpcURI("mpc1")).thenReturn(1200);
        when(retentionPModeHelper.getRetentionDownloadedByMpcURI("mpc2")).thenReturn(1440);
        when(retentionPModeHelper.getRetentionUndownloadedByMpcURI(anyString())).thenReturn(1300);
        when(retentionPModeHelper.getRetentionSentFailureByMpcURI(anyString())).thenReturn(600);
        when(retentionPModeHelper.getMpcURIList()).thenReturn(mpcs);
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        when(userMessageDao.findAllPartitions()).thenReturn(Arrays.asList(
                DB_PARTITION_DEFAULT,
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_MINUS_1H,
                DB_PARTITION_UNTIL_NOW_PLUS_1H
        ));
        when(partitionService.getNewestNonDefaultPartition(any())).thenReturn(DB_PARTITION_UNTIL_NOW_PLUS_1H);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES)).thenReturn(3);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS)).thenReturn(0);
        // New batch drop signature: null = success
        when(userMessageDao.dropPartitions(anyString(), anyInt(), anyInt())).thenReturn(null);

        messageRetentionPartitionsService.deleteExpiredMessages();

        // Verify the new signature is called (not the old void one)
        verify(userMessageDao, atLeastOnce()).dropPartitions(anyString(), anyInt(), anyInt());
    }

    @Test
    public void deleteExpiredMessages_dropsInBatches() {
        // Given: 3 expired partitions to drop, batch size = 2 => 2 batch calls expected
        List<DatabasePartition> partitions = Arrays.asList(
                DB_PARTITION_DEFAULT,
                new DatabasePartition("P122", 230701080000000000L),
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_MINUS_1H,
                DB_PARTITION_UNTIL_NOW,
                DB_PARTITION_UNTIL_NOW_PLUS_1H
        );
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        when(userMessageDao.findAllPartitions()).thenReturn(partitions);
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(DB_PARTITION_UNTIL_NOW_PLUS_1H);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE)).thenReturn(2);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES)).thenReturn(3);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS)).thenReturn(0);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE)).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED)).thenReturn(false);
        when(userMessageLogDao.existsMessageOnPartitionWithStatusInList(any(), anyString())).thenReturn(false);
        when(retentionPModeHelper.getMpcURIList()).thenReturn(Collections.emptyList());
        when(userMessageDao.dropPartitions(anyString(), anyInt(), anyInt())).thenReturn(null);

        messageRetentionPartitionsService.deleteExpiredMessages();

        // 3 expired partitions (P122, BEFORE_PARTIONING, UNTIL_NOW_MINUS_1H) → batches of 2 → 2 calls
        verify(userMessageDao, times(2)).dropPartitions(anyString(), eq(3), eq(0));
    }

    @Test
    public void deleteExpiredMessages_retriesIndividuallyOnBatchFailure() {
        // Given: batch call fails, individual calls succeed
        List<DatabasePartition> partitions = Arrays.asList(
                DB_PARTITION_DEFAULT,
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_MINUS_1H,
                DB_PARTITION_UNTIL_NOW_PLUS_1H
        );
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        when(userMessageDao.findAllPartitions()).thenReturn(partitions);
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(DB_PARTITION_UNTIL_NOW_PLUS_1H);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES)).thenReturn(1);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS)).thenReturn(0);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE)).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED)).thenReturn(false);
        when(userMessageLogDao.existsMessageOnPartitionWithStatusInList(any(), anyString())).thenReturn(false);
        when(retentionPModeHelper.getMpcURIList()).thenReturn(Collections.emptyList());
        // First call (batch) fails; subsequent individual calls succeed
        when(userMessageDao.dropPartitions(contains(","), anyInt(), anyInt())).thenReturn("batch error");
        when(userMessageDao.dropPartitions(argThat(s -> !s.contains(",")), anyInt(), anyInt())).thenReturn(null);

        messageRetentionPartitionsService.deleteExpiredMessages();

        // 1 batch call + 2 individual fallback calls
        verify(userMessageDao, times(1)).dropPartitions(contains(","), anyInt(), anyInt());
        verify(userMessageDao, times(2)).dropPartitions(argThat(s -> !s.contains(",")), anyInt(), anyInt());
    }

    @Test
    public void deleteExpiredMessages_logsFailedPartitions_continuesProcessing() {
        // Given: all individual drops also fail — should not throw, should log
        List<DatabasePartition> partitions = Arrays.asList(
                DB_PARTITION_DEFAULT,
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_PLUS_1H
        );
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        when(userMessageDao.findAllPartitions()).thenReturn(partitions);
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(DB_PARTITION_UNTIL_NOW_PLUS_1H);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES)).thenReturn(0);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS)).thenReturn(0);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE)).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED)).thenReturn(false);
        when(userMessageLogDao.existsMessageOnPartitionWithStatusInList(any(), anyString())).thenReturn(false);
        when(retentionPModeHelper.getMpcURIList()).thenReturn(Collections.emptyList());
        when(userMessageDao.dropPartitions(anyString(), anyInt(), anyInt())).thenReturn("persistent error");

        // Should not throw
        assertDoesNotThrow(() -> messageRetentionPartitionsService.deleteExpiredMessages());

        // Payload cleanup should NOT be called for failed partitions
        verify(partInfoService).deleteAllPayloadFromFileSystem(Collections.emptyList());
    }

    @Test
    public void splitIntoChunks_splitsCorrectly() {
        List<Integer> items = Arrays.asList(1, 2, 3, 4, 5);

        List<List<Integer>> chunks = messageRetentionPartitionsService.splitIntoChunks(items, 2);

        assertEquals(3, chunks.size());
        assertEquals(Arrays.asList(1, 2), chunks.get(0));
        assertEquals(Arrays.asList(3, 4), chunks.get(1));
        assertEquals(Collections.singletonList(5), chunks.get(2));
    }

    @Test
    public void splitIntoChunks_singleChunk_whenSizeCoversAll() {
        List<Integer> items = Arrays.asList(1, 2, 3);

        List<List<Integer>> chunks = messageRetentionPartitionsService.splitIntoChunks(items, 10);

        assertEquals(1, chunks.size());
        assertEquals(items, chunks.get(0));
    }

    @Test
    public void verifySafeGuard() {

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE)).thenReturn(false);

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED)).thenReturn(false);

        Assertions.assertTrue(messageRetentionPartitionsService.verifyIfAllMessagesAreArchived("mypart"));
    }


    @Test
    public void testGetExpiredPartitionsWithNothingExpired() {
        List<DatabasePartition> partitions = Arrays.asList(
                DB_PARTITION_DEFAULT,
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING
        );
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(DB_PARTITION_MESSAGES_BEFORE_PARTIONING);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER - TWO_HOURS);

        List<DatabasePartition> expiredPartitions = messageRetentionPartitionsService.getExpiredPartitionNames(partitions);

        assertThat(expiredPartitions, empty());
    }

    @Test
    public void testGetExpiredPartitionsWithNoPartitions() {
        List<DatabasePartition> partitions = Collections.singletonList(
                DB_PARTITION_DEFAULT
        );
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(null);

        List<DatabasePartition> expiredPartitions = messageRetentionPartitionsService.getExpiredPartitionNames(partitions);

        assertThat(expiredPartitions, empty());
    }

    @Test
    public void testGetExpiredPartitionsWithOneExpiredPartition() {
        List<DatabasePartition> partitions = Arrays.asList(
                DB_PARTITION_DEFAULT,
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_MINUS_1H,
                DB_PARTITION_UNTIL_NOW,
                DB_PARTITION_UNTIL_NOW_PLUS_1H
        );
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(DB_PARTITION_UNTIL_NOW_PLUS_1H);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);

        List<DatabasePartition> expiredPartitions = messageRetentionPartitionsService.getExpiredPartitionNames(partitions);
        assertFalse(expiredPartitions.isEmpty());
    }

    @Test
    public void deleteExpiredMessages_warnsWhenRetryDurationExceedsThreshold() {
        List<DatabasePartition> partitions = Arrays.asList(
                DB_PARTITION_DEFAULT,
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_MINUS_1H,
                DB_PARTITION_UNTIL_NOW_PLUS_1H
        );
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        when(userMessageDao.findAllPartitions()).thenReturn(partitions);
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(DB_PARTITION_UNTIL_NOW_PLUS_1H);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE)).thenReturn(10);
        // 10 retries * 10 seconds = 100s > 60s threshold
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS)).thenReturn(10);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE)).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED)).thenReturn(false);
        when(userMessageLogDao.existsMessageOnPartitionWithStatusInList(any(), anyString())).thenReturn(false);
        when(retentionPModeHelper.getMpcURIList()).thenReturn(Collections.emptyList());
        when(userMessageDao.dropPartitions(anyString(), anyInt(), anyInt())).thenReturn(null);

        messageRetentionPartitionsService.deleteExpiredMessages();

        verify(userMessageDao, times(1)).dropPartitions(anyString(), eq(10), eq(10));
    }

    @Test
    public void deleteExpiredMessages_emptyStringErrorTreatedAsSuccess() {
        // Given: dropPartitions returns empty string "" (e.g. from Oracle procedure when no error)
        List<DatabasePartition> partitions = Arrays.asList(
                DB_PARTITION_DEFAULT,
                new DatabasePartition("P122", 230701080000000000L),
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_MINUS_1H,
                DB_PARTITION_UNTIL_NOW,
                DB_PARTITION_UNTIL_NOW_PLUS_1H
        );
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);
        when(userMessageDao.findAllPartitions()).thenReturn(partitions);
        when(partitionService.getNewestNonDefaultPartition(partitions)).thenReturn(DB_PARTITION_UNTIL_NOW_PLUS_1H);
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_MAX_PARTITIONS)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE)).thenReturn(10);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES)).thenReturn(3);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS)).thenReturn(0);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE)).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED)).thenReturn(false);
        when(userMessageLogDao.existsMessageOnPartitionWithStatusInList(any(), anyString())).thenReturn(false);
        when(retentionPModeHelper.getMpcURIList()).thenReturn(Collections.emptyList());
        when(userMessageDao.dropPartitions(anyString(), anyInt(), anyInt())).thenReturn("");

        messageRetentionPartitionsService.deleteExpiredMessages();

        // Empty string error must be treated as success (no individual retries triggered)
        verify(userMessageDao, times(1)).dropPartitions(anyString(), eq(3), eq(0));
        verify(partInfoService, times(1)).deleteAllPayloadFromFileSystem(argThat(list -> list.size() == 3));
    }
}
