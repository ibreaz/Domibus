package eu.domibus.core.ebms3.receiver.handler;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.*;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.pull.IncomingPullReceiptHandler;
import eu.domibus.core.message.reliability.PushMatcher;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTO;
import eu.domibus.core.message.reliability.ReliabilityDTOBuilder;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.xml.soap.SOAPMessage;
import java.util.List;

import static eu.domibus.logging.DomibusMessageCode.BUS_MESSAGE_RECEIPT_RECEIVED_FAILED;

/**
 * Handles the incoming AS4 receipts for User Messages (that were sent with either PUSH or PULL).
 *
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class IncomingUserMessageReceiptHandler implements IncomingMessageHandler {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(IncomingUserMessageReceiptHandler.class);

    protected Reliability sourceMessageReliability;

    protected final ReliabilityService reliabilityService;
    private final ReliabilityChecker reliabilityChecker;
    private final UserMessageLogDao userMessageLogDao;
    private final EbMS3MessageBuilder messageBuilder;
    private final ResponseHandler responseHandler;
    private final PModeProvider pModeProvider;
    private final UserMessageDao userMessageDao;
    protected final Ebms3Converter ebms3Converter;
    protected final PartInfoDao partInfoDao;
    protected final IncomingPullReceiptHandler incomingPullReceiptHandler;

    private final AuthorizationServiceImpl authorizationServiceImpl;

    private final SecurityProfileProvider securityProfileProvider;

    private final PushMatcher pushMatcher;

    public IncomingUserMessageReceiptHandler(ReliabilityService reliabilityService,
                                             ReliabilityChecker reliabilityChecker,
                                             UserMessageLogDao userMessageLogDao,
                                             EbMS3MessageBuilder messageBuilder,
                                             ResponseHandler responseHandler,
                                             PModeProvider pModeProvider,
                                             UserMessageDao userMessageDao,
                                             Ebms3Converter ebms3Converter,
                                             PartInfoDao partInfoDao,
                                             IncomingPullReceiptHandler incomingPullReceiptHandler,
                                             AuthorizationServiceImpl authorizationServiceImpl,
                                             SecurityProfileProvider securityProfileProvider,
                                             PushMatcher pushMatcher) {
        this.reliabilityService = reliabilityService;
        this.reliabilityChecker = reliabilityChecker;
        this.userMessageLogDao = userMessageLogDao;
        this.messageBuilder = messageBuilder;
        this.responseHandler = responseHandler;
        this.pModeProvider = pModeProvider;
        this.userMessageDao = userMessageDao;
        this.ebms3Converter = ebms3Converter;
        this.partInfoDao = partInfoDao;
        this.incomingPullReceiptHandler = incomingPullReceiptHandler;
        this.authorizationServiceImpl = authorizationServiceImpl;
        this.securityProfileProvider = securityProfileProvider;
        this.pushMatcher = pushMatcher;
    }

    @Transactional
    @Override
    @Timer(clazz = IncomingUserMessageReceiptHandler.class, value = "incoming_user_message_receipt")
    @Counter(clazz = IncomingUserMessageReceiptHandler.class, value = "incoming_user_message_receipt")
    public SOAPMessage processMessage(SOAPMessage request, Ebms3MessagingWithSecurityProfileMetadata ebms3MessagingWithSecurityProfileMetadata) throws EbMS3Exception {
        LOG.debug("Processing UserMessage receipt");

        Ebms3Messaging ebms3Messaging = ebms3MessagingWithSecurityProfileMetadata.getEbms3Messaging();
        String refToMessageId = ebms3Messaging.getSignalMessage().getMessageInfo().getRefToMessageId();
        // the security profile the receipt was signed with, needed to authorize its sender
        SecurityProfile securityProfile = securityProfileProvider.determineSecurityProfile(ebms3MessagingWithSecurityProfileMetadata.getSecurityProfileMetadata());

        return handleIncomingReceipt(request, refToMessageId, securityProfile);
    }

    /**
     * Hands the receipt to the handling of the way the message it refers to was sent, by pull or by push.
     *
     * @param request         the SOAP message carrying the receipt
     * @param messageId       the id of the sent message the receipt refers to
     * @param securityProfile the security profile the receipt was signed with
     * @throws EbMS3Exception when the receipt is not signed by the party the message was sent to
     */
    protected SOAPMessage handleIncomingReceipt(SOAPMessage request, String messageId, SecurityProfile securityProfile) throws EbMS3Exception {
        final UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId, MSHRole.SENDING);
        if (userMessageLog == null) {
            throw new MessageNotFoundException(messageId);
        }
        if(userMessageLog.getUserMessage() != null) {
            UserMessageDefaultService.setMDCContext(userMessageLog.getUserMessage());
        } else {
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
            LOG.putMDC(DomibusLogger.MDC_MESSAGE_ENTITY_ID, String.valueOf(userMessageLog.getEntityId()));
        }
        if (userMessageLog.getProcessingType() == ProcessingType.PULL) {
            return incomingPullReceiptHandler.handlePullRequestReceipt(request, messageId, userMessageLog, securityProfile);
        } else if (userMessageLog.getProcessingType() == ProcessingType.PUSH) {
            return handlePushUserMessageReceipt(request, messageId, userMessageLog, securityProfile);
        } else {
            throw new MessageNotFoundException("Processing type not found for message with ID [" + messageId + "]");
        }
    }

    /**
     * Handles a receipt received on its own connection for a message that was pushed.
     * <p>
     * The sender of the receipt is authorized before anything else: only the party the message was sent to may
     * acknowledge it. A receipt from any other party, even a trusted one, is rejected without touching the message.
     * <p>
     * A receipt that passes the reliability check acknowledges the message. A receipt that does not is rejected and
     * nothing else: its sender is answered with an ebMS error, the reason is recorded in the error log, and the message
     * is left as it was. A receipt that proves nothing is no evidence that the sending failed, so it neither fails the
     * message nor counts as a sending attempt; the message goes on being retried, or waiting for a valid receipt, as if
     * the receipt had not come.
     *
     * @param request         the SOAP message carrying the receipt
     * @param messageId       the id of the sent message the receipt refers to
     * @param userMessageLog  the log of the sent message
     * @param securityProfile the security profile the receipt was signed with
     * @return an error signal when the receipt is refused, or {@code null} when the receipt acknowledged the message
     * @throws EbMS3Exception when the receipt is not signed by the party the message was sent to
     */
    protected SOAPMessage handlePushUserMessageReceipt(SOAPMessage request, String messageId, final UserMessageLog userMessageLog, SecurityProfile securityProfile) throws EbMS3Exception {
        final UserMessage sentUserMessage = userMessageDao.findByEntityId(userMessageLog.getEntityId());
        if (sentUserMessage == null) {
            LOG.error("Received a UserMessage receipt for message [{}] but the user message was not found", messageId);
            throw new MessageNotFoundException(messageId);
        }
        UserMessageDefaultService.setMDCContext(sentUserMessage);
        authorizationServiceImpl.authorizeAsynchronousSignalSender(request, sentUserMessage, securityProfile);

        if (MessageStatus.ACKNOWLEDGED == userMessageLog.getMessageStatus()) {
            LOG.error("Received a UserMessage receipt for an already acknowledged message with status [{}]", userMessageLog.getMessageStatus());
            return messageBuilder.getSoapMessage(EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message(String.format("UserMessage with ID [%s] is already acknowledged", messageId))
                    .refToMessageId(messageId)
                    .build());
        }

        final LegConfiguration legConfiguration;
        final ResponseResult responseResult;
        final ReliabilityChecker.CheckResult reliabilityCheckResult;
        try {
            legConfiguration = pModeProvider.getLegConfiguration(sentUserMessage, MSHRole.SENDING, userMessageLog.getProcessingType());
            LOG.debug("Found leg [{}]", legConfiguration.getName());

            SOAPMessage soapMessage = getSoapMessage(legConfiguration, sentUserMessage);
            responseResult = responseHandler.verifyResponse(request, messageId);

            final Reliability receiptReliability = getReceiptReliability(sentUserMessage, legConfiguration);
            // The check is called with the matcher: the variant without it marks the surrounding transaction for
            // rollback when it rejects a receipt, and the transaction of this handler would then fail to complete
            // instead of answering the sender of the receipt.
            reliabilityCheckResult = reliabilityChecker.check(sentUserMessage.getMessageId(), soapMessage, request, responseResult, receiptReliability, pushMatcher);
        } catch (final EbMS3Exception e) {
            LOG.error("The receipt for message with ID [{}] is rejected", messageId, e);
            // recorded in the error log in a transaction of its own
            reliabilityChecker.handleEbms3Exception(e, sentUserMessage);
            return rejectReceipt(messageId);
        }
        if (ReliabilityChecker.CheckResult.OK != reliabilityCheckResult) {
            LOG.error("The receipt for message with ID [{}] is rejected: the reliability check ended with [{}]", messageId, reliabilityCheckResult);
            // The check reported the failure as its result, without an exception, and wrote nothing to the error log
            // itself: the rejection is recorded here, as it is for a failure the check throws.
            final EbMS3Exception receiptRejected = EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message(String.format("The receipt for message [%s] was rejected: the reliability check ended with [%s]", messageId, reliabilityCheckResult))
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.SENDING)
                    .build();
            reliabilityChecker.handleEbms3Exception(receiptRejected, sentUserMessage);
            return rejectReceipt(messageId);
        }

        final ReliabilityDTO reliabilityDTO = ReliabilityDTOBuilder.builder()
                .userMessageLog(userMessageLog)
                .userMessage(sentUserMessage)
                .reliabilityCheckStatus(reliabilityCheckResult)
                .responseSoapMessage(request)
                .responseResult(responseResult)
                .legConfiguration(legConfiguration)
                .build();
        reliabilityService.handleReliability(reliabilityDTO);

        final boolean isTestMessage = sentUserMessage.isTestMessage();
        LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_RECEIPT_RECEIVED_SUCCESS, ProcessingType.PUSH);
        LOG.businessInfo(isTestMessage ? DomibusMessageCode.BUS_TEST_MESSAGE_SEND_SUCCESS : DomibusMessageCode.BUS_MESSAGE_SEND_SUCCESS,
                ProcessingType.PUSH,
                sentUserMessage.getPartyInfo().getFromParty(), sentUserMessage.getPartyInfo().getToParty());
        return null;
    }

    /**
     * Builds the answer to a receipt that is not a valid receipt for the message it refers to. The message itself is
     * not touched.
     *
     * @param messageId the id of the sent message the receipt refers to
     * @return the ebMS error signal to return to the sender of the receipt
     */
    private SOAPMessage rejectReceipt(String messageId) {
        LOG.businessError(BUS_MESSAGE_RECEIPT_RECEIVED_FAILED, null, ProcessingType.PUSH);
        return messageBuilder.getSoapMessage(EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                .message(String.format("There was an error processing the receipt for message [%s]", messageId))
                .refToMessageId(messageId)
                .build());
    }

    /**
     * Returns how the receipt of a pushed message is checked when it arrives on its own connection.
     * <p>
     * A Split-and-Join source message is not signed, so its receipt is a reception awareness receipt: it echoes the
     * user message and is checked against it. For any other message the leg decides: when it requires non-repudiation,
     * the receipt must list the signed parts of the message with their digests, and echoing the user message is not
     * accepted in their place.
     *
     * @param sentUserMessage  the message the receipt refers to
     * @param legConfiguration the leg the message was sent on
     * @return the reliability to check the receipt with; the receipt has arrived, so it is checked as a response
     * whatever the reply pattern of the leg
     */
    protected Reliability getReceiptReliability(UserMessage sentUserMessage, LegConfiguration legConfiguration) {
        if (sentUserMessage.isSourceMessage()) {
            LOG.debug("The receipt refers to a source message: it is checked as a reception awareness receipt");
            return getSourceMessageReliability();
        }
        final Reliability legReliability = legConfiguration.getReliability();
        final boolean nonRepudiation = legReliability != null && legReliability.isNonRepudiation();
        LOG.debug("The receipt is checked with non repudiation [{}], as configured on leg [{}]", nonRepudiation, legConfiguration.getName());
        final Reliability receiptReliability = new Reliability();
        receiptReliability.setNonRepudiation(nonRepudiation);
        receiptReliability.setReplyPattern(ReplyPattern.RESPONSE);
        return receiptReliability;
    }

    protected SOAPMessage getSoapMessage(LegConfiguration legConfiguration, UserMessage userMessage) throws EbMS3Exception {
        final List<PartInfo> partInfoList = partInfoDao.findPartInfoByUserMessageEntityId(userMessage.getEntityId());
        return messageBuilder.buildSOAPMessage(userMessage, partInfoList, legConfiguration);
    }

    protected Reliability getSourceMessageReliability() {
        if (sourceMessageReliability == null) {
            sourceMessageReliability = new Reliability();
            sourceMessageReliability.setNonRepudiation(false);
            sourceMessageReliability.setReplyPattern(ReplyPattern.RESPONSE);
        }
        return sourceMessageReliability;
    }

}
