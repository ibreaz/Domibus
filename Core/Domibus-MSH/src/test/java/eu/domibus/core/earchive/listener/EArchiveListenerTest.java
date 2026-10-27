package eu.domibus.core.earchive.listener;

import eu.domibus.api.earchive.EArchiveBatchEntity;
import eu.domibus.api.earchive.EArchiveBatchStatus;
import eu.domibus.api.earchive.EArchiveBatchUserMessage;
import eu.domibus.api.earchive.EArchiveBatchUtil;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.earchive.EArchivingDefaultService;
import eu.domibus.core.earchive.eark.FileSystemEArchivePersistence;
import eu.domibus.core.jms.recovery.JmsRecoveryService;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.jms.Message;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVING_NOTIFICATION_DETAILS_ENABLED;

/**
 * @author François Gautier
 * @since 5.0
 */

@ExtendWith(MockitoExtension.class)
class EArchiveListenerTest {


    @InjectMocks
    private EArchiveListener eArchiveListener;

    @Mock
    private EArchiveErrorHandler eArchiveErrorHandler;

    @Mock
    private JmsRecoveryService jmsRecoveryService;

    @Mock
    private FileSystemEArchivePersistence fileSystemEArchivePersistence;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private EArchivingDefaultService eArchivingDefaultService;

    @Mock
    private JmsUtil jmsUtil;

    @Mock
    private EArchiveBatchUtil eArchiveBatchUtil;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    private String batchId;

    private Long entityId;

    private List<EArchiveBatchUserMessage> batchUserMessages;

    @BeforeEach
    public void setUp() {
        batchId = UUID.randomUUID().toString();
        entityId = new Random().nextLong();
        batchUserMessages = Arrays.asList(
                new EArchiveBatchUserMessage(new Random().nextLong(), UUID.randomUUID().toString()),
                new EArchiveBatchUserMessage(new Random().nextLong(), UUID.randomUUID().toString()));
    }

    @Test
    void onMessage_noBatchInfo() {
        Message message = Mockito.mock(Message.class);
        Mockito.when(databaseUtil.getDatabaseUserName()).thenReturn("unitTest");
        Mockito.when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(null);
        Mockito.when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(null);

        eArchiveListener.onMessage(message);

        Mockito.verifyNoInteractions(eArchiveErrorHandler, fileSystemEArchivePersistence, eArchivingDefaultService, eArchiveBatchUtil, domibusPropertyProvider);
    }

    @Test
    void onMessage_ArchiveOK() {
        Message message = Mockito.mock(Message.class);
        EArchiveBatchEntity eArchiveBatch = Mockito.mock(EArchiveBatchEntity.class);
        Mockito.when(databaseUtil.getDatabaseUserName()).thenReturn("unitTest");
        Mockito.when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);
        Mockito.when(jmsUtil.getMessageTypeSafely(message)).thenReturn(EArchiveBatchStatus.ARCHIVED.name());
        Mockito.when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);
        Mockito.when(eArchivingDefaultService.getEArchiveBatch(entityId, true)).thenReturn(eArchiveBatch);
        Mockito.when(eArchiveBatch.geteArchiveBatchUserMessages()).thenReturn(batchUserMessages);
        Mockito.when(eArchiveBatch.getBatchId()).thenReturn("batchId");

        eArchiveListener.onMessage(message);

        Mockito.verify(jmsUtil).setCurrentDomainFromMessage(message);
        Mockito.verify(eArchivingDefaultService).executeBatchIsArchived(eArchiveBatch, batchUserMessages);
        Mockito.verify(eArchivingDefaultService).executeDeleteBatch(eArchiveBatch);
    }
}
