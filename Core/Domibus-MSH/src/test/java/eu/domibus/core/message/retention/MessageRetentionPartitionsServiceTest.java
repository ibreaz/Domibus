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

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVE_ACTIVE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PARTITIONS_DROP_CHECK_MESSAGES_EARCHIVED;
import static eu.domibus.core.message.retention.PartitionService.PARTITION_NAME_REGEXP;
import static eu.domibus.core.message.retention.PartitionServiceTest.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.when;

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
                DB_PARTITION_UNTIL_NOW_MINUS_1H
        ));
        when(partitionService.getPartitionHighValueFromDate(any())).thenReturn(NOW_AS_NUMBER);

        messageRetentionPartitionsService.deleteExpiredMessages();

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
}
