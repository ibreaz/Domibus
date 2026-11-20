package eu.domibus.core.plugin.handler;

import eu.domibus.api.ebms3.Ebms3Constants;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.*;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Mpc;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.jms.recovery.JmsRecoveryCapture;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.MessagingService;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.compression.CompressionException;
import eu.domibus.core.message.dictionary.MpcDictionaryService;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.InvalidPayloadSizeException;
import eu.domibus.core.pmode.PModeDefaultService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.plugin.Submission;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED;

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

    private final MpcDictionaryService mpcDictionaryService;

    private final MpcService mpcService;

    private final DomibusPropertyProvider domibusPropertyProvider;

    private final MessageExchangeService messageExchangeService;

    private final PartInfoService partInfoService;

    private final DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    private final PModeProvider pModeProvider;

    private final BackendMessageValidator backendMessageValidator;

    private final UserMessageValidatorSpiService userMessageValidatorSpiService;

    private final JmsRecoveryCapture jmsRecoveryCapture;

    public MessageSubmitterHelper(UserMessageDefaultService userMessageService,
                                  PModeDefaultService pModeDefaultService, MessagingService messagingService,
                                  UserMessageLogDefaultService userMessageLogService,
                                  PullMessageService pullMessageService,
                                  MpcDictionaryService mpcDictionaryService,
                                  MpcService mpcService,
                                  DomibusPropertyProvider domibusPropertyProvider,
                                  MessageExchangeService messageExchangeService,
                                  PartInfoService partInfoService,
                                  DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider,
                                  PModeProvider pModeProvider,
                                  BackendMessageValidator backendMessageValidator,
                                  UserMessageValidatorSpiService userMessageValidatorSpiService,
                                  JmsRecoveryCapture jmsRecoveryCapture) {
        this.userMessageService = userMessageService;
        this.pModeDefaultService = pModeDefaultService;
        this.messagingService = messagingService;
        this.userMessageLogService = userMessageLogService;
        this.pullMessageService = pullMessageService;
        this.mpcDictionaryService = mpcDictionaryService;
        this.mpcService = mpcService;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.messageExchangeService = messageExchangeService;
        this.partInfoService = partInfoService;
        this.domibusPayloadManagerSpiProvider = domibusPayloadManagerSpiProvider;
        this.pModeProvider = pModeProvider;
        this.backendMessageValidator = backendMessageValidator;
        this.userMessageValidatorSpiService = userMessageValidatorSpiService;
        this.jmsRecoveryCapture = jmsRecoveryCapture;
    }

    /**
     * Persists a submitted message and schedules it for sending without binding a new JMS recovery scope to the transaction.
     * <p>
     * Use this variant when an outer JMS recovery capture scope is already open on the current thread (for example, when a
     * synchronous plugin callback submits a message during incoming-message persistence): if this submission joins the outer
     * transaction, its JMS dispatch message is captured by the already-bound outer scope; if it runs in a {@code REQUIRES_NEW}
     * transaction, avoiding {@link JmsRecoveryCapture#bindToCurrentTransaction()} preserves the suspended outer scope instead
     * of invalidating it.
     */
    @Transactional
    @Timer(clazz = MessageSubmitterHelper.class, value = "persistSentMessage")
    @Counter(clazz = MessageSubmitterHelper.class, value = "persistSentMessage")
    public void persistSentMessage(UserMessage userMessage,
                                   MessageStatus messageStatus,
                                   List<PartInfo> partInfos,
                                   ProcessingType processingType,
                                   LegConfiguration legConfiguration,
                                   final String backendName,
                                   Boolean autoSendIfComplete,
                                   DynamicDiscoveryValueSource dynamicDiscoveryValueSource) {
        doPersistSentMessage(userMessage, messageStatus, partInfos, processingType, legConfiguration, backendName, autoSendIfComplete, dynamicDiscoveryValueSource);
    }

    /**
     * Persists a submitted message, binds the current JMS recovery capture scope to this transaction, and schedules the message
     * for sending.
     * <p>
     * Use this variant only as the transactional action of a top-level
     * {@link eu.domibus.core.jms.recovery.JmsRecoveryService#executeWithJmsRecovery} call that owns this submission's
     * recovery scope.
     */
    @Transactional
    @Timer(clazz = MessageSubmitterHelper.class, value = "persistSentMessage")
    @Counter(clazz = MessageSubmitterHelper.class, value = "persistSentMessage")
    public void persistSentMessageWithJmsRecovery(UserMessage userMessage,
                                                  MessageStatus messageStatus,
                                                  List<PartInfo> partInfos,
                                                  ProcessingType processingType,
                                                  LegConfiguration legConfiguration,
                                                  final String backendName,
                                                  Boolean autoSendIfComplete,
                                                  DynamicDiscoveryValueSource dynamicDiscoveryValueSource) {
        jmsRecoveryCapture.bindToCurrentTransaction();
        doPersistSentMessage(userMessage, messageStatus, partInfos, processingType, legConfiguration, backendName, autoSendIfComplete, dynamicDiscoveryValueSource);
    }

    private void doPersistSentMessage(UserMessage userMessage,
                                      MessageStatus messageStatus,
                                      List<PartInfo> partInfos,
                                      ProcessingType processingType,
                                      LegConfiguration legConfiguration,
                                      final String backendName,
                                      Boolean autoSendIfComplete,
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
                autoSendIfComplete,
                dynamicDiscoveryValueSource);
        if (!sourceMessage) {
            prepareForPushOrPull(userMessage, userMessageLog, legConfiguration, messageStatus);
        }
    }

    public void prepareForPushOrPull(UserMessage userMessage, UserMessageLog userMessageLog,
                                     LegConfiguration legConfiguration, MessageStatus messageStatus) {
        if (MessageStatus.CREATED == messageStatus) {
            // Message has missing payload content - do not send it yet, wait for content upload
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
    private void scheduleForPushOrPull(UserMessage userMessage, UserMessageLog userMessageLog,
                                       LegConfiguration legConfiguration, MessageStatus messageStatus) {
        if (userMessage.isSourceMessage()) {
            LOG.debug("[submit]: Message [{}] is a split-and-join source message; scheduling source message preparation instead of push/pull", userMessage.getMessageId());
            userMessageService.scheduleSourceMessageSending(userMessage.getMessageId(), userMessage.getEntityId());
            return;
        }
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

    public void handleComplexMpc(UserMessage userMessage, eu.domibus.api.model.ProcessingType processingType) {
        if (processingType != eu.domibus.api.model.ProcessingType.PULL) {
            LOG.debug("Not a PULL message, no special handling required for MPC [{}]", userMessage.getMpcValue());
            return;
        }
        if (!mpcService.containsInitiatorParty(userMessage.getMpcValue())) {
            LOG.debug("MPC [{}] does not contain initiator party, no special handling required", userMessage.getMpcValue());
            return;
        }
        // TAXUD PULL scenario, with mpc concatenated wth partyId
        String mpcToPartyId = mpcService.extractInitiator(userMessage.getMpcValue());
        String umToPartyId = userMessage.getPartyInfo().getToParty();
        if (!StringUtils.equals(mpcToPartyId, umToPartyId)) {
            LOG.warn("The To party [{}] is different than the initiator party extracted from the mpc [{}]",
                    umToPartyId, userMessage.getMpcValue());
        }
    }

    public void fillDefaultMpcIfApplicable(UserMessage userMessage) {
        // we need to call this before calling findUserMessageExchangeContext because the mpc is used there
        boolean defaultMpcFromLegEnabled = domibusPropertyProvider.getBooleanProperty(DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED);
        // when the mpc is missing, use Ebms3Constants.DEFAULT_MPC unless Domibus is configured to extract the mpc value from the matching leg configuration
        if (userMessage.getMpc() == null && !defaultMpcFromLegEnabled) {
            userMessage.setMpc(mpcDictionaryService.findOrCreateMpc(Ebms3Constants.DEFAULT_MPC));
        }
    }

    public void fillMpcIfNull(UserMessage userMessage, LegConfiguration legConfiguration) {
        if (userMessage.getMpc() != null) {
            LOG.debug("MPC already set on UserMessage, not overwriting it");
            return;
        }

        // use mpc from leg, if possible; use default mpc in other cases
        // we do not read the property DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED here because it is read in fillDefaultMpcIfApplicable
        Mpc legMpc = legConfiguration.getDefaultMpc();
        String mpc = legMpc != null ? legMpc.getQualifiedName() : Ebms3Constants.DEFAULT_MPC;
        MpcEntity mpcEntity = mpcDictionaryService.findOrCreateMpc(mpc);

        userMessage.setMpc(mpcEntity);
    }

    public MessageStatus determineInitialStatus(Submission submission, List<PartInfo> partInfos, eu.domibus.api.model.ProcessingType processingType) {
        if (isAutoSendExplicitlyFalse(submission) || hasPayloadsWithMissingContent(partInfos)) {
            return MessageStatus.CREATED;
        }
        return messageExchangeService.getMessageStatusForProcessingType(processingType).getMessageStatus();
    }

    public boolean isAutoSendExplicitlyFalse(Submission submission) {
        return Boolean.FALSE.equals(submission.getAutoSendIfComplete());
    }

    public boolean hasPayloadsWithMissingContent(List<PartInfo> partInfos) {
        if (partInfos == null || partInfos.isEmpty()) {
            return false;
        }
        return partInfos.stream().anyMatch(partInfoService::hasMissingContent);
    }

    public boolean hasContent(PartInfo partInfo) {
        return partInfo != null && partInfo.getPayloadDatahandler() != null
                && !partInfoService.hasMissingContent(partInfo);
    }

    public void fillMDC(Submission submission) {
        if (StringUtils.isNotEmpty(submission.getMessageId())) {
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, submission.getMessageId());
            LOG.debug("Add message ID to LOG MDC [{}]", submission.getMessageId());
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ROLE, MSHRole.SENDING.name());
        }
    }

    public void executeSaveMessage(Runnable saveOperation, String backendName, String messageId, LegConfiguration legConfiguration, List<PartInfo> partInfos) throws EbMS3Exception {
        try {
            saveOperation.run();
        } catch (CompressionException exc) {
            LOG.businessError(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION_FAILURE, messageId);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0303)
                    .message(exc.getMessage())
                    .refToMessageId(messageId)
                    .cause(exc)
                    .mshRole(MSHRole.SENDING)
                    .build();
        } catch (InvalidPayloadSizeException e) {
            final DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain();

            if (!domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase() && !e.isPayloadSavedAsync()) {
                //in case of Split&Join async payloads saving - PartInfo.getFileName will not point
                //to internal storage folder so we will not delete them
                partInfoService.clearFileSystemPayloadsPartInfo(partInfos);
            }
            LOG.businessError(DomibusMessageCode.BUS_PAYLOAD_INVALID_SIZE, legConfiguration.getPayloadProfile().getMaxSize(), legConfiguration.getPayloadProfile().getName());
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message(e.getMessage())
                    .refToMessageId(messageId)
                    .cause(e)
                    .mshRole(MSHRole.SENDING)
                    .build();
        } catch (DataIntegrityViolationException e) {
            LOG.error("Could not persist message [{}]", messageId, e);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                    .message("Could not persist message [" + messageId + "]. It could be that you are submitting a message with an id which already exists.")
                    .refToMessageId(messageId)
                    .cause(e)
                    .mshRole(MSHRole.SENDING)
                    .build();
        }
    }

    public void submitScheduledMessage(UserMessage userMessage, UserMessageLog userMessageLog) throws EbMS3Exception {
        ProcessingType processingType = userMessageLog.getProcessingType();
        MessageStatus targetStatus = messageExchangeService.getMessageStatusForProcessingType(processingType).getMessageStatus();

        // Resolve PMode leg before status transition so a missing/invalid leg does not move message out of CREATED.
        LegConfiguration legConfiguration = pModeProvider.getLegConfiguration(userMessage, MSHRole.SENDING, processingType);

        // Phase 2 strict validation:
        // When message leaves CREATED (manual send or auto-schedule), validate the FULL payload set.
        // This ensures required payload profile rules are enforced at send time, while create-draft remains partial-friendly.
        List<PartInfo> allPartInfos = partInfoService.findPartInfo(userMessage.getEntityId());
        userMessageValidatorSpiService.validate(userMessage, allPartInfos);
        backendMessageValidator.validateProfilesForNonDraft(userMessage, allPartInfos, legConfiguration);

        // For ON_DEMAND PULL (CREATED -> READY_TO_PULL), anchor retry/expiration window at explicit submit time,
        // not at initial draft creation time.
        if (processingType == ProcessingType.PULL) {
            userMessageLog.setScheduled(new Date());
        }

        LOG.info("[submitScheduledMessage] Transitioning message [{}] from CREATED to [{}]", userMessage.getMessageId(), targetStatus);

        userMessageLogService.updateUserMessageStatus(userMessage, userMessageLog, targetStatus);

        scheduleForPushOrPull(userMessage, userMessageLog, legConfiguration, targetStatus);
    }

}


