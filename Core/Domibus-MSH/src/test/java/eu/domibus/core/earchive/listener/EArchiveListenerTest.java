package eu.domibus.core.earchive.listener;

import eu.domibus.api.earchive.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.earchive.EArchivingDefaultService;
import eu.domibus.core.earchive.eark.DomibusEARKSIPResult;
import eu.domibus.core.earchive.eark.FileSystemEArchivePersistence;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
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
    @Disabled("EDELIVERY-16641")
    void onMessage_noBatchFound() {
        Message message = Mockito.mock(Message.class);
        Mockito.when(databaseUtil.getDatabaseUserName()).thenReturn("unitTest");
        Mockito.when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);
        Mockito.when(jmsUtil.getMessageTypeSafely(message)).thenReturn("QUEUED");
        Mockito.when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);
        Mockito.when(eArchivingDefaultService.getEArchiveBatch(entityId, true)).thenThrow(new DomibusEArchiveException("eArchive batch not found for batchId: [" + entityId + "]"));

        eArchiveListener.onMessage(message);

        Mockito.verify(jmsUtil, Mockito.never()).setCurrentDomainFromMessage(message);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void onMessage_noMessages() {
        Message message = Mockito.mock(Message.class);
        EArchiveBatchEntity eArchiveBatch = Mockito.mock(EArchiveBatchEntity.class);
        DomibusEARKSIPResult domibusEARKSIPResult = Mockito.mock(DomibusEARKSIPResult.class);
        Long firstUserMessageEntityId = 220511070000001204L;
        Long lastUserMessageEntityId = 220511080000001204L;

        Mockito.when(databaseUtil.getDatabaseUserName()).thenReturn("unitTest");
        Mockito.when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);
        Mockito.when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);
        Mockito.when(jmsUtil.getMessageTypeSafely(message)).thenReturn(EArchiveBatchStatus.EXPORTED.name());
        Mockito.when(eArchivingDefaultService.getEArchiveBatch(entityId, true)).thenReturn(eArchiveBatch);
        Mockito.when(eArchiveBatch.getDateRequested()).thenReturn(new Date());
        Mockito.when(eArchiveBatch.geteArchiveBatchUserMessages()).thenReturn(null);
        Mockito.when(eArchiveBatch.getBatchId()).thenReturn("batchId");
        Mockito.when(eArchiveBatch.getRequestType()).thenReturn(EArchiveRequestType.CONTINUOUS);
        Mockito.when(eArchiveBatchUtil.getMessageStartDate(null, 0)).thenReturn(firstUserMessageEntityId);
        Mockito.when(eArchiveBatchUtil.getLastIndex(null)).thenReturn(100);
        Mockito.when(eArchiveBatchUtil.getMessageStartDate(null, 100)).thenReturn(lastUserMessageEntityId);
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVING_NOTIFICATION_DETAILS_ENABLED)).thenReturn(true);
        Mockito.when(fileSystemEArchivePersistence.createEArkSipStructure(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any())).thenReturn(domibusEARKSIPResult);
        Mockito.when(domibusEARKSIPResult.getManifestChecksum()).thenReturn("sha256:test");

        eArchiveListener.onMessage(message);

        Mockito.verify(jmsUtil).setCurrentDomainFromMessage(message);
        Mockito.verify(eArchivingDefaultService).setStatus(eArchiveBatch, EArchiveBatchStatus.STARTED);
        Mockito.verify(eArchiveBatchUtil).getMessageIds(Mockito.any());
        Mockito.verify(eArchiveBatch).setManifestChecksum("sha256:test");
        Mockito.verify(eArchivingDefaultService).executeBatchIsExported(Mockito.eq(eArchiveBatch), Mockito.any());
        Mockito.verify(domibusEARKSIPResult).getDirectory();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void onMessage_ok() {
        Message message = Mockito.mock(Message.class);
        EArchiveBatchEntity eArchiveBatch = Mockito.mock(EArchiveBatchEntity.class);
        DomibusEARKSIPResult domibusEARKSIPResult = Mockito.mock(DomibusEARKSIPResult.class);
        Long firstUserMessageEntityId = 220511070000001204L;
        Long lastUserMessageEntityId = 220511080000001204L;

        Mockito.when(databaseUtil.getDatabaseUserName()).thenReturn("unitTest");
        Mockito.when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);
        Mockito.when(jmsUtil.getMessageTypeSafely(message)).thenReturn(EArchiveBatchStatus.EXPORTED.name());
        Mockito.when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);
        Mockito.when(eArchivingDefaultService.getEArchiveBatch(entityId, true)).thenReturn(eArchiveBatch);
        Mockito.when(eArchiveBatch.geteArchiveBatchUserMessages()).thenReturn(batchUserMessages);
        Mockito.when(eArchiveBatch.getDateRequested()).thenReturn(new Date());
        Mockito.when(eArchiveBatch.getRequestType()).thenReturn(EArchiveRequestType.CONTINUOUS);
        Mockito.when(domibusEARKSIPResult.getManifestChecksum()).thenReturn("sha256:test");
        Mockito.when(eArchiveBatchUtil.getMessageStartDate(batchUserMessages, 0)).thenReturn(firstUserMessageEntityId);
        Mockito.when(eArchiveBatchUtil.getLastIndex(batchUserMessages)).thenReturn(100);
        Mockito.when(eArchiveBatchUtil.getMessageStartDate(batchUserMessages, 100)).thenReturn(lastUserMessageEntityId);
        Mockito.when(eArchiveBatchUtil.getBatchMessageDate(firstUserMessageEntityId)).thenReturn(new Date());
        Mockito.when(eArchiveBatchUtil.getBatchMessageDate(lastUserMessageEntityId)).thenReturn(new Date());
        Mockito.when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVING_NOTIFICATION_DETAILS_ENABLED)).thenReturn(true);
        Mockito.when(fileSystemEArchivePersistence.createEArkSipStructure(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any())).thenReturn(domibusEARKSIPResult);
        Mockito.when(eArchiveBatch.getBatchId()).thenReturn(batchId);

        eArchiveListener.onMessage(message);

        Mockito.verify(jmsUtil).setCurrentDomainFromMessage(message);
        Mockito.verify(eArchivingDefaultService).executeBatchIsExported(Mockito.eq(eArchiveBatch), Mockito.any());
        Mockito.verify(eArchiveBatchUtil).getMessageIds(Mockito.any());
        Mockito.verify(eArchiveBatch).setManifestChecksum("sha256:test");
        Mockito.verify(eArchivingDefaultService).setStatus(eArchiveBatch, EArchiveBatchStatus.STARTED);
        Mockito.verify(domibusEARKSIPResult).getDirectory();
        Mockito.verify(databaseUtil).getDatabaseUserName();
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
