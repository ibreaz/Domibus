package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptService;
import eu.domibus.api.message.attempt.MessageAttemptStatus;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.security.ChainCertificateInvalidException;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.MessageSender;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import org.apache.commons.lang3.Validate;
import org.apache.cxf.interceptor.Fault;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.soap.SOAPFaultException;

import java.sql.Timestamp;
import java.util.List;
import java.util.Set;

/**
 * Class responsible for sending SourceMessages on the local endpoint(SplitAndJoin)
 *
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class SourceMessageSender implements MessageSender {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SourceMessageSender.class);
    private static final Set<MessageStatus> ALLOWED_STATUSES = Set.of(MessageStatus.SEND_ENQUEUED, MessageStatus.WAITING_FOR_RETRY, MessageStatus.READY_TO_PULL);

    @Autowired
    private PModeProvider pModeProvider;

    @Autowired
    private MSHDispatcher mshDispatcher;

    @Autowired
    private EbMS3MessageBuilder messageBuilder;

    @Autowired
    private ReliabilityChecker reliabilityChecker;

    @Autowired
    private MessageAttemptService messageAttemptService;

    @Autowired
    private MessageExchangeService messageExchangeService;

    @Autowired
    protected DomibusTaskExecutor domainTaskExecutor;

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    protected SplitAndJoinService splitAndJoinService;

    @Autowired
    SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    protected PartInfoDao partInfoDao;

    @Override
    public Set<MessageStatus> getAllowedStatusesForSending() {
        // Source messages are sent to the local endpoint when SEND_ENQUEUED or WAITING_FOR_RETRY as regular PUSH messages, but also when READY_TO_PULL for PULL messages
        return ALLOWED_STATUSES;
    }

    static boolean canSplit(UserMessageLog sourceLog) {
        return ALLOWED_STATUSES.contains(sourceLog.getMessageStatus()) && !isRetryPending(sourceLog);
    }

    private static boolean isRetryPending(UserMessageLog sourceLog) {
        return sourceLog.getMessageStatus() == MessageStatus.WAITING_FOR_RETRY && sourceLog.getScheduled() == null;
    }

    @Override
    public void sendMessage(final UserMessage userMessage, final UserMessageLog userMessageLog) {
        if (isRetryPending(userMessageLog)) {
            LOG.debug("Split retry for source [{}] has not been queued", userMessage.getMessageId());
            return;
        }
        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        domainTaskExecutor.submitLongRunningTask(
                () -> doSendMessage(userMessage, userMessageLog),
                currentDomain,
                null,
                null);
    }

    protected void doSendMessage(final UserMessage userMessage, final UserMessageLog userMessageLog) {
        String messageId = userMessage.getMessageId();
        UserMessageDefaultService.setMDCContext(userMessage);

        LOG.debug("Sending SourceMessage");

        MessageAttempt attempt = new MessageAttempt();
        attempt.setMessageId(messageId);
        attempt.setStartDate(new Timestamp(System.currentTimeMillis()));
        MessageAttemptStatus attemptStatus = MessageAttemptStatus.SUCCESS;
        String attemptError = null;

        ReliabilityChecker.CheckResult reliabilityCheck = ReliabilityChecker.CheckResult.SEND_FAIL;
        try {
            final MessageExchangeConfiguration exchangeConfig = pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, userMessageLog.getProcessingType());
            LOG.debug("Message exchange configuration found : [{}]", exchangeConfig);
            LegConfiguration legConfiguration = pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg());

            Party sendingParty = pModeProvider.getPartyByName(exchangeConfig.getSenderParty());
            Validate.notNull(sendingParty, "Initiator party was not found");
            Party receiverParty = pModeProvider.getPartyByName(exchangeConfig.getReceiverParty());
            Validate.notNull(receiverParty, "Responder party was not found");

            SecurityProfileConfiguration securityProfileConfiguration;
            try {
                securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(legConfiguration.getSecurity().getSecurityProfile());
                Validate.notNull(securityProfileConfiguration, "Security configuration was not found");
            } catch (final SecurityProfileException | NullPointerException e) {
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                        .message("No security configuration found")
                        .mshRole(MSHRole.SENDING)
                        .cause(e)
                        .build();
            }

            try {
                messageExchangeService.verifyReceiverCertificate(securityProfileConfiguration, legConfiguration, receiverParty.getName());
                messageExchangeService.verifySenderCertificate(securityProfileConfiguration, legConfiguration, sendingParty.getName());
            } catch (ChainCertificateInvalidException cciEx) {
                LOG.securityError(DomibusMessageCode.SEC_INVALID_X509CERTIFICATE, cciEx);
                attemptError = cciEx.getMessage();
                attemptStatus = MessageAttemptStatus.ABORT;
                LOG.error("Cannot handle request for message:[{}], Certificate is not valid or it has been revoked ", messageId, cciEx);
                LOG.info("Skipped checking the reliability for message [{}]: message sending has been aborted", messageId);
                return;
            }

            final List<PartInfo> partInfoList = partInfoDao.findPartInfoByUserMessageEntityId(userMessage.getEntityId());
            final SOAPMessage soapMessage = messageBuilder.buildSOAPMessage(userMessage, partInfoList, legConfiguration);
            mshDispatcher.dispatchLocal(userMessage, soapMessage, legConfiguration);
            reliabilityCheck = ReliabilityChecker.CheckResult.OK;
        } catch (final SOAPFaultException soapFEx) {
            LOG.error("A SOAP fault occurred when sending source message with ID [{}]", messageId, soapFEx);
            if (soapFEx.getCause() instanceof Fault && soapFEx.getCause().getCause() instanceof EbMS3Exception) {
                reliabilityChecker.handleEbms3Exception((EbMS3Exception) soapFEx.getCause().getCause(), userMessage);
            }
            attemptError = soapFEx.getMessage();
            attemptStatus = MessageAttemptStatus.ERROR;
        } catch (final EbMS3Exception e) {
            LOG.error("EbMS3 exception occurred when sending source message with ID [{}]", messageId, e);
            reliabilityChecker.handleEbms3Exception(e, userMessage);
            attemptError = e.getMessage();
            attemptStatus = MessageAttemptStatus.ERROR;
        } catch (Throwable t) {
            //NOSONAR: Catching Throwable is done on purpose in order to even catch out of memory exceptions in case large files are sent.
            LOG.error("Error occurred when sending source message with ID [{}]", messageId, t);
            attemptError = t.getMessage();
            attemptStatus = MessageAttemptStatus.ERROR;
            throw t;
        } finally {
            try {
                if (ReliabilityChecker.CheckResult.SEND_FAIL == reliabilityCheck) {
                    splitAndJoinService.setSourceMessageAsFailed(userMessage);
                }

                attempt.setError(attemptError);
                attempt.setStatus(attemptStatus);
                attempt.setEndDate(new Timestamp(System.currentTimeMillis()));
                attempt.setUserMessageEntityId(userMessage.getEntityId());
                messageAttemptService.create(attempt);

                LOG.debug("Finished sending SourceMessage");
                UserMessageDefaultService.clearMDCContext();
            } catch (Exception ex) {
                LOG.error("Finally exception when marking message as failed", ex);
            }
        }
    }
}
