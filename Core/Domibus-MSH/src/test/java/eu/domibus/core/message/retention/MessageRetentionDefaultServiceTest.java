package eu.domibus.core.message.retention;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.model.DatabasePartition;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessageLogDto;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.api.util.DbSchemaUtil;
import eu.domibus.core.message.*;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.RetentionPModeHelper;
import eu.domibus.core.shutdown.DomibusShutdownService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.annotation.Qualifier;

import jakarta.jms.Queue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.atomic.AtomicBoolean;

import static eu.domibus.core.message.retention.PartitionService.DEFAULT_PARTITION;
import static eu.domibus.jms.spi.InternalJMSConstants.RETENTION_MESSAGE_QUEUE;
import static org.mockito.Mockito.*;

/**
 * @author soumya chandran
 * @since 5.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageRetentionDefaultServiceTest {
    public static final DatabasePartition DB_PARTITION_DEFAULT = new DatabasePartition(DEFAULT_PARTITION, 220000000000000000L);
    public static final DatabasePartition DB_PARTITION_MESSAGES_BEFORE_PARTIONING = new DatabasePartition("P123", 230701090000000000L);
    public static final DatabasePartition DB_PARTITION_UNTIL_NOW_MINUS_1H = new DatabasePartition("SYS_P111", 230702080000000000L);

    @InjectMocks
    MessageRetentionDefaultService messageRetentionDefaultService;
    @Mock
    RetentionPModeHelper retentionPModeHelper;
    @Mock
    UserMessageDao userMessageDao;
    @Mock
    MessageRetentionPartitionsService retentionPartitionsService;
    @Mock
    DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    UserMessageLogDao userMessageLogDao;
    @Mock
    JMSManager jmsManager;
    @Mock
    @Qualifier(RETENTION_MESSAGE_QUEUE)
    Queue retentionMessageQueue;
    @Mock
    UserMessageDeletionService deletionService;
    @Mock
    UserMessageServiceHelper userMessageServiceHelper;
    @Mock
    PartInfoService partInfoService;
    @Mock
    BackendNotificationService backendNotificationService;
    @Mock
    DatabaseUtil databaseUtil;

    @Mock
    DomibusShutdownService domibusShutdownService;

    @Mock
    MessageGroupDao messageGroupDao;

    @Test
    void finishesPayloadNotificationBeforeStoppingAtTheNextMpc() {
        AtomicBoolean stopping = new AtomicBoolean();
        when(domibusShutdownService.isStopping()).thenAnswer(invocation -> stopping.get());
        when(retentionPModeHelper.getMpcURIList()).thenReturn(List.of("firstMpc", "secondMpc"));
        when(retentionPModeHelper.getRetentionDownloadedByMpcURI(anyString())).thenReturn(10);
        UserMessageLogDto first = new UserMessageLogDto(1L, "first", MSHRole.RECEIVING);
        List<UserMessageLogDto> messages = List.of(first);
        when(userMessageLogDao.getDownloadedUserMessagesOlderThan(any(), eq("firstMpc"), any(), anyBoolean()))
                .thenReturn(messages);
        doAnswer(invocation -> {
            stopping.set(true);
            return null;
        }).when(deletionService).clearPayloadData(messages);

        messageRetentionDefaultService.deleteExpiredMessages();

        verify(backendNotificationService).notifyMessageBatchDeleted(argThat(batch -> batch.size() == 1));
        verify(userMessageLogDao, never()).getDownloadedUserMessagesOlderThan(any(), eq("secondMpc"), any(), anyBoolean());
        verify(retentionPartitionsService, never()).getAllPartitionNames();
    }

    @Test
    public void deleteExpiredMessagesTest_WithPartitionedDB() {
        List<String> mpcs = new ArrayList<>();
        mpcs.add("mpc1");
        mpcs.add("mpc2");

        List<DatabasePartition> allPartitionNames = Arrays.asList(
                DB_PARTITION_DEFAULT,
                DB_PARTITION_MESSAGES_BEFORE_PARTIONING,
                DB_PARTITION_UNTIL_NOW_MINUS_1H
        );

        List<DatabasePartition> expiredPartitionNames = new ArrayList<>();
        expiredPartitionNames.add(new DatabasePartition("P123", 1L));
        expiredPartitionNames.add(new DatabasePartition("SYS_P111", 2L));

        List<String> emptyPartitions = new ArrayList<>();
        emptyPartitions.add("P123");
        when(retentionPModeHelper.getRetentionDownloadedByMpcURI("mpc1")).thenReturn(1200);
        when(retentionPModeHelper.getRetentionDownloadedByMpcURI("mpc2")).thenReturn(1440);
        when(retentionPModeHelper.getMpcURIList()).thenReturn(mpcs);
        when(databaseUtil.isPartitionable()).thenReturn(true);
        when(retentionPartitionsService.getAllPartitionNames()).thenReturn(allPartitionNames);
        when(retentionPartitionsService.getExpiredPartitionNames(allPartitionNames)).thenReturn(expiredPartitionNames);
        when(messageRetentionDefaultService.getEmptyPartitionNames(expiredPartitionNames.stream().map(DatabasePartition::getPartitionName).collect(Collectors.toList()))).thenReturn(emptyPartitions);

        messageRetentionDefaultService.deleteExpiredMessages();
        verify(userMessageDao).dropPartitions("P123", 0, 0);
    }

    @Test
    public void deleteExpiredMessagesTest_WithOutPartitionedDB() {
        List<String> mpcs = new ArrayList<>();
        mpcs.add("mpc1");
        mpcs.add("mpc2");

        List<DatabasePartition> allPartitionNames = new ArrayList<>();

        when(retentionPModeHelper.getRetentionDownloadedByMpcURI("mpc1")).thenReturn(1200);

        when(retentionPModeHelper.getRetentionDownloadedByMpcURI("mpc2")).thenReturn(1440);

        when(retentionPModeHelper.getMpcURIList()).thenReturn(mpcs);

        when(databaseUtil.isPartitionable()).thenReturn(true);

        when(retentionPartitionsService.getAllPartitionNames()).thenReturn(allPartitionNames);

        messageRetentionDefaultService.deleteExpiredMessages();
        verify(userMessageDao, never()).dropPartitions(anyString(), anyInt(), anyInt());
    }
}
