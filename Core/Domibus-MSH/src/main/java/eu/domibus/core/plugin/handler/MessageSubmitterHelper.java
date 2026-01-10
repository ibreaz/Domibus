package eu.domibus.core.plugin.handler;

import eu.domibus.api.model.*;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.message.MessagingService;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.core.pmode.PModeDefaultService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Service used for submitting messages (split from MessageSubmitterImpl)
 *
 * @author Ion Perpegel
 * @since 5.1
 */
@Service
public class MessageSubmitterHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSubmitterHelper.class);

    protected final UserMessageDefaultService userMessageService;

    protected final PModeDefaultService pModeDefaultService;

    private final MessagingService messagingService;

    private final UserMessageLogDefaultService userMessageLogService;

    private final PullMessageService pullMessageService;

    private final PModeProvider pModeProvider;

    public MessageSubmitterHelper(UserMessageDefaultService userMessageService,
                                  PModeDefaultService pModeDefaultService, MessagingService messagingService,
                                  UserMessageLogDefaultService userMessageLogService,
                                  PullMessageService pullMessageService,
                                  PModeProvider pModeProvider) {
        this.userMessageService = userMessageService;
        this.pModeDefaultService = pModeDefaultService;
        this.messagingService = messagingService;
        this.userMessageLogService = userMessageLogService;
        this.pullMessageService = pullMessageService;
        this.pModeProvider = pModeProvider;
    }

    @Transactional
    @Timer(clazz = MessageSubmitterHelper.class, value = "persistSentMessage")
    @Counter(clazz = MessageSubmitterHelper.class, value = "persistSentMessage")
    public void persistSentMessage(UserMessage userMessage,
                                   MessageStatus messageStatus,
                                   List<PartInfo> partInfos,
                                   ProcessingType processingType,
                                   LegConfiguration legConfiguration,
                                   final String backendName,
                                   DynamicDiscoveryValueSource dynamicDiscoveryValueSource) {
        messagingService.saveUserMessageAndPayloads(userMessage, partInfos, MSHRole.SENDING);

        final boolean sourceMessage = userMessage.isSourceMessage();
        final UserMessageLog userMessageLog = userMessageLogService.save(
                legConfiguration,
                userMessage,
                messageStatus.toString(),
                pModeDefaultService.getNotificationStatus(legConfiguration).toString(),
                MSHRole.SENDING.toString(),
                processingType,
                getMaxAttempts(legConfiguration),
                backendName,
                dynamicDiscoveryValueSource);
        if (!sourceMessage) {
            prepareForPushOrPull(userMessage, userMessageLog, legConfiguration, messageStatus);
        }
    }

    public void prepareForPushOrPull(UserMessage userMessage, UserMessageLog userMessageLog,
                                     LegConfiguration legConfiguration, MessageStatus messageStatus) {
        if (MessageStatus.CREATED == messageStatus) {
            // Message has missing payload content - do not send yet, wait for content upload
            LOG.info("[submit]:Message:[{}] has status CREATED - waiting for payload content upload before sending", userMessage.getMessageId());
            return;
        }
        scheduleForPushOrPull(userMessage, userMessageLog, legConfiguration, messageStatus);
    }

    /**
     * Schedules a message for sending (PUSH) or adds a pull lock (PULL) based on message status.
     * This method assumes the message is ready to be sent - no CREATED status check is performed.
     *
     * @param userMessage      the user message
     * @param userMessageLog   the user message log
     * @param legConfiguration the leg configuration (required for PULL)
     * @param messageStatus    the target message status (READY_TO_PULL or SEND_ENQUEUED)
     */
    public void scheduleForPushOrPull(UserMessage userMessage, UserMessageLog userMessageLog,
                                      LegConfiguration legConfiguration, MessageStatus messageStatus) {
        if (MessageStatus.READY_TO_PULL != messageStatus) {
            // Sends message to the proper queue if not a message to be pulled.
            userMessageService.scheduleSending(userMessage, userMessageLog);
        } else {
            LOG.debug("[submit]:Message:[{}] add pull message lock", userMessage.getMessageId());
            pullMessageService.addPullMessageLock(userMessage, userMessage.getPartyInfo().getToParty(), legConfiguration, userMessageLog);
        }
    }

    public int getMaxAttempts(LegConfiguration legConfiguration) {
        return (legConfiguration.getReceptionAwareness() == null ? 1 : legConfiguration.getReceptionAwareness().getRetryCount()) + 1; // counting retries after the first send attempt
    }

    /**
     * Get backend name for a user message.
     * Delegates to UserMessageLogDefaultService.
     */
    public String getBackendNameForMessage(UserMessage userMessage) {
        return userMessageLogService.getBackendNameForMessage(userMessage);
    }

}
