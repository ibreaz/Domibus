package eu.domibus.core.earchive.listener;

import eu.domibus.api.earchive.EArchiveBatchStatus;
import eu.domibus.api.jms.BrokerMessage;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.AlertModuleConfiguration;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.EventProperties;
import eu.domibus.core.message.BrokerMessageListener;
import eu.domibus.core.alerts.service.EventService;
import eu.domibus.core.util.BrokerMessageUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.MDCKey;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * @author François Gautier
 * @since 5.0
 */
@Component
public class EArchiveNotificationDlqListener implements BrokerMessageListener {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(EArchiveNotificationDlqListener.class);

    private final DatabaseUtil databaseUtil;

    private final BrokerMessageUtil brokerMessageUtil;

    private final EventService eventService;

    public EArchiveNotificationDlqListener(
            DatabaseUtil databaseUtil,
            BrokerMessageUtil brokerMessageUtil,
            EventService eventService) {
        this.databaseUtil = databaseUtil;
        this.brokerMessageUtil = brokerMessageUtil;
        this.eventService = eventService;
    }

    @Override
    @MDCKey(cleanOnStart = true, cleanAllCustom = true)
    public void onMessage(BrokerMessage message) {
        LOG.putMDC(DomibusLogger.MDC_USER, databaseUtil.getDatabaseUserName());

        String batchId = brokerMessageUtil.getStringPropertySafely(message, MessageConstants.BATCH_ID);

        Long entityId = brokerMessageUtil.getLongPropertySafely(message, MessageConstants.BATCH_ENTITY_ID);
        if (StringUtils.isBlank(batchId) || entityId == null) {
            LOG.error("Could not get the batchId [{}] and/or entityId [{}]", batchId, entityId);
            return;
        }
        brokerMessageUtil.setCurrentDomainFromMessage(message);

        LOG.info("Notification failed for batchId [{}] and entityId [{}]", batchId, entityId);

        EArchiveBatchStatus notificationType = EArchiveBatchStatus.valueOf(brokerMessageUtil.getStringPropertySafely(message, MessageConstants.NOTIFICATION_TYPE));

        LOG.debug("Creating Alert for batch [{}] [{}]", notificationType, batchId);
        eventService.enqueueEvent(EventType.ARCHIVING_NOTIFICATION_FAILED, batchId, new EventProperties(batchId, notificationType.name()));
    }

}
