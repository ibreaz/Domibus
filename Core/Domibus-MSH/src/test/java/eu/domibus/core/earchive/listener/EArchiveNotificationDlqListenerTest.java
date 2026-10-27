package eu.domibus.core.earchive.listener;

import eu.domibus.api.earchive.EArchiveBatchEntity;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.AlertModuleConfiguration;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.jms.Message;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class EArchiveNotificationDlqListenerTest {

    @InjectMocks
    private EArchiveNotificationDlqListener eArchiveNotificationDlqListener;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private JmsUtil jmsUtil;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private EventService eventService;

    @Mock
    AlertConfigurationService alertConfigurationService;

    private final long entityId = 1L;

    private final String batchId = UUID.randomUUID().toString();

    @Test
    void onMessageExported_ok(final @Mock Message message,
            @Mock EArchiveBatchEntity eArchiveBatch,
            @Mock AlertModuleConfiguration alertConfiguration) {

        when(databaseUtil.getDatabaseUserName()).thenReturn("test");

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);

        when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE)).thenReturn("EXPORTED");

        eArchiveNotificationDlqListener.onMessage(message);
    }

    @Test
    void onMessageExported_NotificationTypeUnknown(final @Mock Message message,
            @Mock EArchiveBatchEntity eArchiveBatch,
            @Mock AlertModuleConfiguration alertConfiguration
    ) {

        when(databaseUtil.getDatabaseUserName()).thenReturn("test");

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID)).thenReturn(batchId);

        when(jmsUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID)).thenReturn(entityId);

        when(jmsUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE)).thenReturn("UNKNOWN");

        Assertions.assertThrows(IllegalArgumentException.class, () -> eArchiveNotificationDlqListener.onMessage(message));
        verify(jmsUtil).setCurrentDomainFromMessage(message);

    }
}
