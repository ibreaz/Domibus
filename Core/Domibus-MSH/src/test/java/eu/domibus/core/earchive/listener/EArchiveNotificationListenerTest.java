package eu.domibus.core.earchive.listener;

import eu.domibus.api.earchive.EArchiveBatchEntity;
import eu.domibus.api.earchive.EArchiveBatchUtil;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.archive.client.api.ArchiveWebhookApi;
import eu.domibus.archive.client.model.BatchNotification;
import eu.domibus.core.earchive.EArchivingDefaultService;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;

import jakarta.jms.Message;
import java.util.UUID;

import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class EArchiveNotificationListenerTest {

    @InjectMocks
    private EArchiveNotificationListener eArchiveNotificationListener;

    @Mock
    private DatabaseUtil databaseUtil;
    @Mock
    private EArchivingDefaultService eArchivingDefaultService;
    @Mock
    private JmsUtil jmsUtil;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private EArchiveBatchUtil eArchiveBatchUtil;
    @Mock
    private ArchiveWebhookApi eArchivingClientApi;
    @Mock
    ObjectProvider<ArchiveWebhookApi> objectProvider;

    private final long entityId = 1L;

    private final String batchId = UUID.randomUUID().toString();

    @Test
    @Disabled("EDELIVERY-16641")
    void onMessageExported_ok(@Mock Message message,
            @Mock EArchiveBatchEntity eArchiveBatch,
            @Mock BatchNotification batchNotification) {

        when(databaseUtil.getDatabaseUserName()).thenReturn("test");

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);

        when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE)).thenReturn("EXPORTED");

        when(eArchivingDefaultService.getEArchiveBatch(entityId, true)).thenReturn(eArchiveBatch);

        when(eArchiveNotificationListener.buildBatchNotification(eArchiveBatch)).thenReturn(batchNotification);

        eArchiveNotificationListener.onMessage(message);

    }

    @Test
    @Disabled("EDELIVERY-16641")
    void onMessageExported_ok_basicAuth(@Mock Message message,
            @Mock EArchiveBatchEntity eArchiveBatch,
            @Mock BatchNotification batchNotification,
            @Mock ArchiveWebhookApi apiClient) {

        when(databaseUtil.getDatabaseUserName()).thenReturn("test");

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);

        when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE)).thenReturn("EXPORTED");

        when(eArchivingDefaultService.getEArchiveBatch(entityId, true)).thenReturn(eArchiveBatch);

        when(eArchiveNotificationListener.buildBatchNotification(eArchiveBatch)).thenReturn(batchNotification);

        eArchiveNotificationListener.onMessage(message);
    }

    @Test
    void onMessageExported_NotificationTypeUnknown(@Mock Message message,
            @Mock EArchiveBatchEntity eArchiveBatch) {

        when(databaseUtil.getDatabaseUserName()).thenReturn("test");

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);

        when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE)).thenReturn("UNKNOWN");

        Assertions.assertThrows(EArchiveException.class, () -> eArchiveNotificationListener.onMessage(message));

    }
}
