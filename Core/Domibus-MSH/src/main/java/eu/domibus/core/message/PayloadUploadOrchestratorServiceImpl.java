package eu.domibus.core.message;

import eu.domibus.api.message.MessageSchedulingService;
import eu.domibus.api.message.PayloadUploadOrchestratorService;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrator implementation for payload upload and message scheduling.
 * Coordinates between data persistence (PartInfoService) and
 * business policy decisions (MessageSchedulingService).
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class PayloadUploadOrchestratorServiceImpl implements PayloadUploadOrchestratorService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PayloadUploadOrchestratorServiceImpl.class);

    private final PartInfoService partInfoService;
    private final MessageSchedulingService messageSchedulingService;
    private final UserMessageDao userMessageDao;

    public PayloadUploadOrchestratorServiceImpl(PartInfoService partInfoService,
                                                MessageSchedulingService messageSchedulingService,
                                                UserMessageDao userMessageDao) {
        this.partInfoService = partInfoService;
        this.messageSchedulingService = messageSchedulingService;
        this.userMessageDao = userMessageDao;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void storePayloadAndScheduleIfReady(Long messageEntityId, String contentId, java.io.InputStream content, String mimeType, PayloadType payloadType) {
        LOG.debug("Orchestrating payload upload for message [{}] and contentId [{}], payloadType=[{}]", messageEntityId, contentId, payloadType);

        // Fetch UserMessage ONCE to avoid duplicate queries downstream
        UserMessage userMessage = userMessageDao.findByEntityId(messageEntityId);
        if (userMessage == null) {
            throw new MessageNotFoundException(messageEntityId);
        }

        // Step 1: Store payload (data persistence only)
        partInfoService.storePayloadContent(userMessage, contentId, content, mimeType, payloadType);

        // Step 2: Check scheduling policy and trigger if enabled
        // Now runs with full visibility of payload changes from step 1
        messageSchedulingService.scheduleIfAutoSendEnabled(userMessage);

        LOG.info("Payload upload and scheduling check completed for message [{}]", messageEntityId);
    }
}
