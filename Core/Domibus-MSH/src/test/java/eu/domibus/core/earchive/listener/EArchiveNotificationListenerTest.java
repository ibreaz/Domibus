package eu.domibus.core.earchive.listener;

import eu.domibus.api.earchive.EArchiveBatchEntity;
import eu.domibus.api.earchive.EArchiveBatchUtil;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.archive.client.api.ArchiveWebhookApi;
import eu.domibus.archive.client.model.BatchNotification;
import eu.domibus.core.earchive.EArchivingDefaultService;
import eu.domibus.core.util.BrokerMessageUtil;
import eu.domibus.messaging.MessageConstants;
import mockit.Expectations;
import mockit.Injectable;
import mockit.Tested;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;

import java.util.UUID;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(JMockitExtension.class)
class EArchiveNotificationListenerTest {

    @Tested
    private EArchiveNotificationListener eArchiveNotificationListener;

    @Injectable
    private DatabaseUtil databaseUtil;
    @Injectable
    private EArchivingDefaultService eArchivingDefaultService;
    @Injectable
    private BrokerMessageUtil brokerMessageUtil;
    @Injectable
    private DomibusPropertyProvider domibusPropertyProvider;
    @Injectable
    private EArchiveBatchUtil eArchiveBatchUtil;
    @Injectable
    private ArchiveWebhookApi eArchivingClientApi;
    @Injectable
    ObjectProvider<ArchiveWebhookApi> objectProvider;

    private final long entityId = 1L;

    private final String batchId = UUID.randomUUID().toString();

    @Test
    void onMessageExported_ok(@Injectable BrokerMessage message,
                                     @Injectable EArchiveBatchEntity eArchiveBatch,
                                     @Injectable BatchNotification batchNotification) {

        new Expectations(eArchiveNotificationListener) {{
            databaseUtil.getDatabaseUserName();
            result = "test";

            brokerMessageUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID);
            result = batchId;

            brokerMessageUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID);
            result = entityId;

            brokerMessageUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE);
            result = "EXPORTED";

            eArchivingDefaultService.getEArchiveBatch(entityId, true);
            result = eArchiveBatch;

            eArchiveNotificationListener.buildBatchNotification(eArchiveBatch);
            result = batchNotification;
        }};

        eArchiveNotificationListener.onMessage(message);

    }

    @Test
    void onMessageExported_ok_basicAuth(@Injectable BrokerMessage message,
                                               @Injectable EArchiveBatchEntity eArchiveBatch,
                                               @Injectable BatchNotification batchNotification,
                                               @Injectable ArchiveWebhookApi apiClient) {

        new Expectations(eArchiveNotificationListener) {{
            databaseUtil.getDatabaseUserName();
            result = "test";

            brokerMessageUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID);
            result = batchId;

            brokerMessageUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID);
            result = entityId;

            brokerMessageUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE);
            result = "EXPORTED";

            eArchivingDefaultService.getEArchiveBatch(entityId, true);
            result = eArchiveBatch;

            eArchiveNotificationListener.buildBatchNotification(eArchiveBatch);
            result = batchNotification;

        }};

        eArchiveNotificationListener.onMessage(message);
    }

    @Test
    void onMessageExported_NotificationTypeUnknown(@Injectable BrokerMessage message,
                                                   @Injectable EArchiveBatchEntity eArchiveBatch) {

        new Expectations() {{
            databaseUtil.getDatabaseUserName();
            result = "test";

            brokerMessageUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID);
            result = batchId;

            brokerMessageUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID);
            result = entityId;

            brokerMessageUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE);
            result = "UNKNOWN";

        }};

        Assertions.assertThrows(EArchiveException.class, () -> eArchiveNotificationListener.onMessage(message));

    }
}
