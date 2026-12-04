package eu.domibus.core.ebms3.receiver.leg;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.binding.soap.SoapMessage;

import static eu.domibus.core.crypto.TrustContextUserMessageResolver.ANSWERED_USER_MESSAGE;

/**
 * @author Thomas Dussart
 * @since 3.3
 */

public class ReceiptLegConfigurationExtractor extends AbstractSignalLegConfigurationExtractor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ReceiptLegConfigurationExtractor.class);

    private final UserMessageDao userMessageDao;
    private final UserMessageLogDao userMessageLogDao;
    private final PModeProvider pModeProvider;

    public ReceiptLegConfigurationExtractor(SoapMessage message, Ebms3Messaging messaging, UserMessageDao userMessageDao,
                                            UserMessageLogDao userMessageLogDao, PModeProvider pModeProvider) {
        super(message, messaging);
        this.userMessageDao = userMessageDao;
        this.userMessageLogDao = userMessageLogDao;
        this.pModeProvider = pModeProvider;
    }

    @Override
    protected String getMessageId() {
        return ebms3Messaging.getSignalMessage().getMessageInfo().getMessageId();
    }

    @Override
    protected void process(SecurityProfile securityProfile) throws EbMS3Exception {
        LOG.debug("Extracting configuration for receipt");
        String messageId = ebms3Messaging.getSignalMessage().getMessageInfo().getRefToMessageId();
        String receiptId = ebms3Messaging.getSignalMessage().getMessageInfo().getMessageId();
        //@thom check it the MessageAcknowledge service is not a better choice here. The getMessage is not exposed via the api.
        final UserMessage userMessage = userMessageDao.findByMessageId(messageId, MSHRole.SENDING);
        if (userMessage == null) {
            LOG.error("No message found for message id [{}]; could not process incoming receipt with id [{}] and timestamp [{}]", messageId, receiptId, ebms3Messaging.getSignalMessage().getMessageInfo().getTimestamp());
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("Message with ID [" + messageId + "] does not exist")
                    .refToMessageId(receiptId)
                    .build();
        }
        MessageExchangeConfiguration exchangeConfig;
        // Resolve the original UserMessage's processing configuration. Its destination is the receipt's
        // sender, so passing the receipt profile here would compare against the wrong party.
        // SetPolicyInServerInterceptor configures receipt security from the receipt's own metadata.
        if (userMessage.isSplitAndJoin()) {
            // for split and join messages, we need to retrieve the UserMessageLog to find out the processing type (PUSH or PULL)
            final UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(userMessage.getEntityId());
            if (userMessageLog == null) {
                LOG.error("No message log found for message id [{}] by message entity id [{}]; could not process incoming receipt with id [{}] and timestamp [{}]", messageId, userMessage.getEntityId(), receiptId, ebms3Messaging.getSignalMessage().getMessageInfo().getTimestamp());
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                        .message("Message with ID [" + messageId + "] does not exist")
                        .refToMessageId(receiptId)
                        .build();
            }
            exchangeConfig = pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, userMessageLog.getProcessingType());
            LOG.debug("Exchange context (split and join context): [{}]", exchangeConfig);
        } else {
            // if not split and join, this must be a pull receipt
            exchangeConfig = pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PULL);
            LOG.debug("Exchange context (pull exchange): [{}]", exchangeConfig);
        }
        setUpMessage(exchangeConfig);
        // given to the IAM provider when it verifies the signing certificate of this receipt or error
        message.getExchange().put(ANSWERED_USER_MESSAGE, userMessage);
    }

}
