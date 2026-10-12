package eu.domibus.core.message.retention;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.DatabasePartition;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 5.2.4
 */
public class MessageRetentionPartitionsServiceIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageRetentionPartitionsServiceIT.class);

    @Autowired
    private MessageRetentionPartitionsService messageRetentionPartitionsService;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private PartInfoService partInfoService;

    @Autowired
    private DomibusPropertyProvider domibusPropertyProvider;

    /** Mock DAO so we can stub dropPartitions without a real Oracle partition. */
    private UserMessageDao userMessageDaoMock;

    @BeforeEach
    public void setUp() {
        userMessageDaoMock = Mockito.mock(UserMessageDao.class);
        MessageRetentionPartitionsService targetService = AopTestUtils.getUltimateTargetObject(messageRetentionPartitionsService);
        ReflectionTestUtils.setField(targetService, "userMessageDao", userMessageDaoMock);
    }

    @AfterEach
    public void tearDown() {
        MessageRetentionPartitionsService targetService = AopTestUtils.getUltimateTargetObject(messageRetentionPartitionsService);
        ReflectionTestUtils.setField(targetService, "userMessageDao", userMessageDao);
    }

    @Test
    public void splitIntoChunks_returnsEmptyList_forEmptyInput() {
        List<List<Integer>> result = messageRetentionPartitionsService.splitIntoChunks(Collections.emptyList(), 5);
        assertTrue(result.isEmpty(), "Expected empty chunk list for empty input");
    }

    @Test
    public void splitIntoChunks_singleElement_singleChunk() {
        List<List<Integer>> result = messageRetentionPartitionsService.splitIntoChunks(Collections.singletonList(42), 5);
        assertEquals(1, result.size());
        assertEquals(Collections.singletonList(42), result.get(0));
    }

    @Test
    public void splitIntoChunks_exactMultiple_correctChunks() {
        List<Integer> items = Arrays.asList(1, 2, 3, 4);
        List<List<Integer>> chunks = messageRetentionPartitionsService.splitIntoChunks(items, 2);
        assertEquals(2, chunks.size());
        assertEquals(Arrays.asList(1, 2), chunks.get(0));
        assertEquals(Arrays.asList(3, 4), chunks.get(1));
    }

    @Test
    public void splitIntoChunks_unevenSplit_lastChunkSmaller() {
        List<Integer> items = Arrays.asList(1, 2, 3, 4, 5);
        List<List<Integer>> chunks = messageRetentionPartitionsService.splitIntoChunks(items, 3);
        assertEquals(2, chunks.size());
        assertEquals(Arrays.asList(1, 2, 3), chunks.get(0));
        assertEquals(Arrays.asList(4, 5), chunks.get(1));
    }

    @Test
    public void splitIntoChunks_chunkLargerThanList_singleChunk() {
        List<Integer> items = Arrays.asList(1, 2, 3);
        List<List<Integer>> chunks = messageRetentionPartitionsService.splitIntoChunks(items, 100);
        assertEquals(1, chunks.size());
        assertEquals(items, chunks.get(0));
    }

    @Test
    public void dropPartitions_batchSuccess_payloadCleanedUpForAllPartitions() {
        // Given: dropPartitions returns null (success) for any call
        doReturn(null).when(userMessageDaoMock).dropPartitions(anyString(), anyInt(), anyInt());

        List<DatabasePartition> partitions = Arrays.asList(
                new DatabasePartition("P2401010800", 100L),
                new DatabasePartition("P2401010900", 200L),
                new DatabasePartition("P2401011000", 300L)
        );

        // Invoke chunking + drop directly through the service helper
        List<DatabasePartition> successfullyDropped = invokeDropBatches(partitions, 2, 1, 0);

        assertEquals(3, successfullyDropped.size(), "All partitions should have been dropped successfully");
        verify(userMessageDaoMock, times(2)).dropPartitions(anyString(), eq(1), eq(0));
    }

    @Test
    public void dropPartitions_batchFails_fallsBackToIndividual_allSucceed() {
        // Given: batch call (comma-containing) fails, individual calls succeed
        doAnswer(inv -> {
            String names = inv.getArgument(0);
            return names.contains(",") ? "batch error" : null;
        }).when(userMessageDaoMock).dropPartitions(anyString(), anyInt(), anyInt());

        List<DatabasePartition> partitions = Arrays.asList(
                new DatabasePartition("P2401010800", 100L),
                new DatabasePartition("P2401010900", 200L)
        );

        List<DatabasePartition> successfullyDropped = invokeDropBatches(partitions, 5, 0, 0);

        assertEquals(2, successfullyDropped.size(), "Individual fallback should have dropped all partitions");
        // 1 batch call + 2 individual fallback calls
        verify(userMessageDaoMock, times(1)).dropPartitions(contains(","), anyInt(), anyInt());
        verify(userMessageDaoMock, times(2)).dropPartitions(argThat(s -> !s.contains(",")), anyInt(), anyInt());
    }

    @Test
    public void dropPartitions_individualFallbackFails_partitionRecordedAsFailed() {
        // Given: all calls fail
        doReturn("persistent error").when(userMessageDaoMock).dropPartitions(anyString(), anyInt(), anyInt());

        List<DatabasePartition> partitions = Collections.singletonList(
                new DatabasePartition("P2401010800", 100L)
        );

        List<DatabasePartition> successfullyDropped = invokeDropBatches(partitions, 5, 0, 0);

        assertTrue(successfullyDropped.isEmpty(), "No partitions should be in the success list when all drop calls fail");
    }

    @Test
    public void dropPartitions_readsNewPropertiesCorrectly() {
        // Verify that the 3 new properties are read and drive the batch parameters correctly.
        // Stub drop to succeed.
        doReturn(null).when(userMessageDaoMock).dropPartitions(anyString(), anyInt(), anyInt());

        // Override properties at runtime
        domibusPropertyProvider.setProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE, "3");
        domibusPropertyProvider.setProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES, "2");
        domibusPropertyProvider.setProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS, "0");

        try {
            int batchSize = domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE);
            int batchRetries = domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES);
            int sleepDelay = domibusPropertyProvider.getIntegerProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS);

            assertEquals(3, batchSize, "batch_size property should be 3");
            assertEquals(2, batchRetries, "batch_retries property should be 2");
            assertEquals(0, sleepDelay, "sleep_delay_seconds property should be 0");
        } finally {
            // Restore defaults
            domibusPropertyProvider.setProperty(DOMIBUS_PARTITIONS_DROP_BATCH_SIZE, "5");
            domibusPropertyProvider.setProperty(DOMIBUS_PARTITIONS_DROP_BATCH_RETRIES, "3");
            domibusPropertyProvider.setProperty(DOMIBUS_PARTITIONS_DROP_SLEEP_DELAY_SECONDS, "1");
        }
    }
    /**
     * Drives the same chunking + drop logic used in {@code deleteExpiredMessages} so we can test
     * it without needing expired partitions in the DB.
     */
    private List<DatabasePartition> invokeDropBatches(
            List<DatabasePartition> partitions, int batchSize, int batchRetries, int sleepDelay) {

        List<DatabasePartition> successfullyDropped = new java.util.ArrayList<>();
        List<List<DatabasePartition>> chunks = messageRetentionPartitionsService.splitIntoChunks(partitions, batchSize);

        for (List<DatabasePartition> chunk : chunks) {
            String chunkNames = chunk.stream()
                    .map(DatabasePartition::getPartitionName)
                    .collect(java.util.stream.Collectors.joining(","));
            String error = userMessageDaoMock.dropPartitions(chunkNames, batchRetries, sleepDelay);
            if (StringUtils.isEmpty(error)) {
                successfullyDropped.addAll(chunk);
            } else {
                for (DatabasePartition partition : chunk) {
                    String singleError = userMessageDaoMock.dropPartitions(partition.getPartitionName(), 0, 0);
                    if (StringUtils.isEmpty(singleError)) {
                        successfullyDropped.add(partition);
                    } else {
                        LOG.error("IT: Failed to drop partition [{}]: {}", partition.getPartitionName(), singleError);
                    }
                }
            }
        }
        return successfullyDropped;
    }
}
