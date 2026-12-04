package eu.domibus.core.ebms3.sender;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.message.SignalMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.UserMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.message.attempt.MessageAttemptStatus;
import eu.domibus.api.model.*;
import eu.domibus.api.party.PartyNotReachableException;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.ChainCertificateInvalidException;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.jms.recovery.JmsRecoveryService;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.SoapService;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTOBuilder;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryHelper;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusMessageCode;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.soap.SOAPFaultException;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.Validate;
import org.apache.cxf.helpers.DOMUtils;
import org.apache.cxf.interceptor.Fault;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.w3c.dom.Element;

import java.sql.Timestamp;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;
import static eu.domibus.logging.DomibusMessageCode.BUS_MESSAGE_RECEIPT_RECEIVED_FAILED;
import static eu.domibus.logging.DomibusMessageCode.BUS_MESSAGE_RECEIPT_RECEIVED_SUCCESS;

/**
 * Common logic for sending AS4 messages to C3
 *
 * @author Cosmin Baciu
 * @since 4.1
 */
public abstract class AbstractUserMessageSender implements MessageSender {

    @Autowired
    protected JmsRecoveryService jmsRecoveryService;

    @Autowired
    protected UserMessageSoapEnvelopeSpiDelegate userMessageSoapEnvelopeSpiDelegate;

    @Autowired
    protected PModeProvider pModeProvider;

    @Autowired
    protected PModeService pModeService;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected DynamicDiscoveryHelper dynamicDiscoveryHelper;

    @Autowired
    protected SoapUtil soapUtil;

    @Autowired
    protected MSHDispatcher mshDispatcher;

    @Autowired
    protected EbMS3MessageBuilder messageBuilder;

    @Autowired
    protected ReliabilityChecker reliabilityChecker;

    @Autowired
    protected ResponseHandler responseHandler;

    @Autowired
    protected MessageExchangeService messageExchangeService;

    @Autowired
    protected PolicyService policyService;

    @Autowired
    protected ReliabilityService reliabilityService;

    @Autowired
    private ErrorLogService errorLogService;

    @Autowired
    protected UserMessageServiceHelper userMessageServiceHelper;

    @Autowired
    protected AuthorizationServiceImpl authorizationServiceImpl;

    @Autowired
    protected SoapService soapService;

    @Autowired
    @Lazy
    SmartRetryService smartRetryService;

    @Autowired
    SignalMessageSoapEnvelopeSpiDelegate signalMessageSoapEnvelopeSpiDelegate;

    @Autowired
    SecurityProfileProviderImpl securityProfileProvider;

    @Override
    @Timer(clazz = AbstractUserMessageSender.class, value = "outgoing_user_message")
    @Counter(clazz = AbstractUserMessageSender.class, value = "outgoing_user_message")
    public void sendMessage(final UserMessage userMessage, final UserMessageLog userMessageLog) {
        String messageId = userMessage.getMessageId();

        MessageAttempt attempt = new MessageAttempt();
        attempt.setMessageId(messageId);
        attempt.setStartDate(new Timestamp(System.currentTimeMillis()));
        attempt.setStatus(MessageAttemptStatus.SUCCESS);

        ReliabilityChecker.CheckResult reliabilityCheckResult = ReliabilityChecker.CheckResult.SEND_FAIL;
        ResponseResult responseResult = null;
        SOAPMessage responseSoapMessage = null;
        String requestRawXMLMessage = null;

        LegConfiguration legConfiguration = null;
        final MessageExchangeConfiguration messageExchangeConfiguration;

        ReliabilityDTOBuilder reliabilityDTOBuilder = ReliabilityDTOBuilder.builder()
                .userMessage(userMessage)
                .userMessageLog(userMessageLog);
        try {
            try {
                validateBeforeSending(userMessage);
            } catch (DomibusCoreException e) {
                getLog().error("Validation exception: message [{}] will not be send", messageId, e);
                attempt.setError(e.getMessage());
                attempt.setStatus(MessageAttemptStatus.ABORT);
                // this flag is used in the final clause
                reliabilityCheckResult = ReliabilityChecker.CheckResult.ABORT;
                return;
            }

            final DynamicDiscoveryValueSource dynamicDiscoveryValueSource = getDynamicDiscoveryValueSource(userMessageLog.getDynamicDiscoveryValueSource());
            messageExchangeConfiguration = pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, dynamicDiscoveryValueSource);
            getLog().debug("PMode found [{}]", messageExchangeConfiguration);
            legConfiguration = pModeProvider.getLegConfigurationByName(messageExchangeConfiguration.getLeg());

            try {
                smartRetryService.smartCheckDestinationParty(userMessage, userMessageLog);
            } catch (PartyNotReachableException e) {
                getLog().debug("Retry attempt for message [{}] skipped because destination party [{}] is not yet reachable. Calculating the next attempt ...", userMessage.getMessageId(), userMessage.getPartyInfo().getToParty());
                attempt.setError("Destination party not reachable");
                attempt.setStatus(MessageAttemptStatus.ERROR);
                // this flag is used in the final clause
                reliabilityCheckResult = ReliabilityChecker.CheckResult.SEND_FAIL;
                return;
            }

            getLog().debug("Message exchange configuration is [{}]", messageExchangeConfiguration);
            Party sendingParty = pModeProvider.getPartyByName(messageExchangeConfiguration.getSenderParty());
            Validate.notNull(sendingParty, "Initiator party was not found");
            Party receiverParty = pModeProvider.getPartyByName(messageExchangeConfiguration.getReceiverParty());
            Validate.notNull(receiverParty, "Responder party was not found");


            SecurityProfileConfiguration securityProfileConfiguration;
            try {
                securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationForSending(legConfiguration, receiverParty);

                //set the resolved security profile in the user message log to be saved in the database;
                //a legacy configuration means security profiles are not used, so no security profile is recorded
                userMessageLog.setSecurityProfile(securityProfileConfiguration.isLegacyConfiguration() ? null : securityProfileConfiguration.getSecurityProfile().getCode());
            } catch (final SecurityProfileException e) {
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                        .message("No security configuration found")
                        .mshRole(MSHRole.SENDING)
                        .cause(e)
                        .build();
            }

            if (!policyService.isNoSecurityPolicy(securityProfileConfiguration)) {
                try {
                    messageExchangeService.verifyReceiverCertificate(securityProfileConfiguration, legConfiguration, receiverParty.getName());
                    messageExchangeService.verifySenderCertificate(securityProfileConfiguration, legConfiguration, sendingParty.getName());
                } catch (ChainCertificateInvalidException cciEx) {
                    getLog().securityError(DomibusMessageCode.SEC_INVALID_X509CERTIFICATE, cciEx);
                    attempt.setError(cciEx.getMessage());
                    attempt.setStatus(MessageAttemptStatus.ERROR);
                    // this flag is used in the finally clause
                    reliabilityCheckResult = ReliabilityChecker.CheckResult.SEND_FAIL;
                    getLog().error("Cannot handle request for message:[{}], Certificate is not valid or it has been revoked ", messageId, cciEx);
                    errorLogService.createErrorLog(messageId, ErrorCode.EBMS_0004, cciEx.getMessage(), MSHRole.SENDING, userMessage);
                    return;
                }
            }

            getLog().debug("PMode found : [{}]", messageExchangeConfiguration);
            SOAPMessage requestSoapMessage = createSOAPMessage(userMessage, legConfiguration);

            String receiverUrl = pModeService.getReceiverPartyEndpoint(receiverParty.getName(), receiverParty.getEndpoint(),
                    receiverParty.isDynamic(), userMessage, dynamicDiscoveryValueSource);
            requestSoapMessage = userMessageSoapEnvelopeSpiDelegate.beforeSigningAndEncryption(requestSoapMessage);

            boolean hasAttachments = requestSoapMessage.countAttachments() > 0;
            responseSoapMessage = mshDispatcher.dispatch(requestSoapMessage, receiverUrl, hasAttachments, securityProfileConfiguration, legConfiguration, messageExchangeConfiguration.getPmodeKey());
            signalMessageSoapEnvelopeSpiDelegate.afterReceiving(responseSoapMessage);

            requestRawXMLMessage = soapUtil.getRawXMLMessage(requestSoapMessage);
            // The sender of the response is authorized before the response is read: reading it throws the ebMS error
            // that the response carries, which is the error of the receiver only when the receiver signed it.
            authorizeResponseSender(responseSoapMessage, userMessage, securityProfileConfiguration);
            responseResult = responseHandler.verifyResponse(responseSoapMessage, messageId);

            reliabilityCheckResult = reliabilityChecker.check(messageId, requestSoapMessage, responseSoapMessage, responseResult, legConfiguration.getReliability());
        } catch (final SOAPFaultException soapFEx) {
            getLog().error("A SOAP fault occurred when sending message with ID [{}]", messageId, soapFEx);
            if (soapFEx.getCause() instanceof Fault && soapFEx.getCause().getCause() instanceof EbMS3Exception) {
                reliabilityChecker.handleEbms3Exception((EbMS3Exception) soapFEx.getCause().getCause(), userMessage);
            }
            attempt.setError(soapFEx.getMessage());
            attempt.setStatus(MessageAttemptStatus.ERROR);
            reliabilityDTOBuilder.throwable(soapFEx);
        } catch (final EbMS3Exception e) {
            getLog().error("EbMS3 exception occurred when sending message with ID [{}]", messageId, e);
            reliabilityChecker.handleEbms3Exception(e, userMessage);
            attempt.setError(e.getMessage());
            attempt.setStatus(MessageAttemptStatus.ERROR);
            reliabilityDTOBuilder.throwable(e);
        } catch (Throwable t) {
            //NOSONAR: Catching Throwable is done on purpose in order to even catch out of memory exceptions in case large files are sent.
            getLog().error("Error occurred when sending message with ID [{}]", messageId, t);
            attempt.setError(t.getMessage());
            attempt.setStatus(MessageAttemptStatus.ERROR);
            reliabilityDTOBuilder.throwable(t);
        } finally {
            final Boolean isTestMessage = userMessage.isTestMessage();
            if (isTestMessage) {
                String destinationParty = userMessage.getPartyInfo().getToParty();
                if (smartRetryService.isSmartRetryEnabledForParty(destinationParty)) {
                    smartRetryService.updatePartyState(attempt.getStatus().name(), destinationParty);
                }
            }
            reliabilityDTOBuilder
                    .reliabilityCheckStatus(reliabilityCheckResult)
                    .requestRawXMLMessage(requestRawXMLMessage)
                    .responseSoapMessage(responseSoapMessage)
                    .responseResult(responseResult)
                    .legConfiguration(legConfiguration)
                    .attempt(attempt);

            getLog().debug("Invoking reliability processing for PUSH result [{}] and message [{}]",
                    reliabilityCheckResult, messageId);
            jmsRecoveryService.executeWithJmsRecovery(messageId,
                    () -> reliabilityService.handleReliability(reliabilityDTOBuilder.build()),
                    failure -> getLog().warn("JMS notification commit failed after reliability processing committed for message [{}]; preserving the committed business outcome",
                            messageId, failure));
            if (ReliabilityChecker.CheckResult.OK == reliabilityCheckResult) {
                getLog().businessInfo(BUS_MESSAGE_RECEIPT_RECEIVED_SUCCESS, ProcessingType.PUSH);
                getLog().businessInfo(isTestMessage ? DomibusMessageCode.BUS_TEST_MESSAGE_SEND_SUCCESS : DomibusMessageCode.BUS_MESSAGE_SEND_SUCCESS,
                        ProcessingType.PUSH,
                        userMessage.getPartyInfo().getFromParty(), userMessage.getPartyInfo().getToParty());
            } else {
                getLog().businessError(BUS_MESSAGE_RECEIPT_RECEIVED_FAILED, null, ProcessingType.PUSH);
            }
        }
    }

    protected DynamicDiscoveryValueSource getDynamicDiscoveryValueSource(DynamicDiscoveryValueSource userProvidedDynamicDiscoveryValueSource) {
        if (BooleanUtils.isFalse(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY))) {
            getLog().debug("Dynamic discovery is disabled, no dynamic discovery value source will be retrieved");
            return null;
        }

        return dynamicDiscoveryHelper.resolveDynamicDiscoveryValueSource(userProvidedDynamicDiscoveryValueSource);
    }

    protected void validateBeforeSending(final UserMessage userMessage) {
        //can be overridden by child implementations
    }

    /**
     * Requires the response to the sent message to be signed by the party the message was sent to. The receipt of any
     * other party, even a trusted one, does not acknowledge the message, and the ebMS error of any other party is not
     * reported as the error of the receiver.
     * <p>
     * A response without security, such as an unsigned ebMS error, identifies no sender and is not authorized here: it
     * can only make the sending attempt fail.
     *
     * @param response                     the response received on the back channel
     * @param userMessage                  the message that was sent
     * @param securityProfileConfiguration the security profile configuration the message was sent with
     * @throws EbMS3Exception when the response is signed by another party, with the ebMS error to report for it
     */
    protected void authorizeResponseSender(final SOAPMessage response, final UserMessage userMessage, final SecurityProfileConfiguration securityProfileConfiguration) throws EbMS3Exception {
        final SecurityProfile responseSecurityProfile = getResponseSecurityProfile(response, securityProfileConfiguration);
        try {
            authorizationServiceImpl.authorizeSynchronousSignalSender(response, userMessage, responseSecurityProfile);
        } catch (final EbMS3Exception e) {
            getLog().error("The sender of the response to message [{}] is not authorized: the response must be signed by the party the message was sent to", userMessage.getMessageId(), e);
            throw e;
        }
    }

    /**
     * Returns the security profile the response was secured with. It is the profile of the sent message, unless Domibus
     * is configured to determine the profile of a response from the response itself, as the other access point may then
     * answer with another profile.
     *
     * @param response                     the response received on the back channel
     * @param securityProfileConfiguration the security profile configuration the message was sent with
     * @return the security profile of the response
     * @throws EbMS3Exception when the security profile cannot be determined from the response
     */
    protected SecurityProfile getResponseSecurityProfile(final SOAPMessage response, final SecurityProfileConfiguration securityProfileConfiguration) throws EbMS3Exception {
        if (BooleanUtils.isNotTrue(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE))) {
            getLog().debug("The response uses the security profile of the sent message");
            return securityProfileConfiguration.getSecurityProfile();
        }
        try {
            final Element soapEnvelope = (Element) DOMUtils.getDomElement(response.getSOAPPart().getEnvelope());
            final Ebms3MessagingWithSecurityProfileMetadata messagingWithSecurityProfileMetadata = soapService.getMessageWithSecurityProfileMetadata(soapEnvelope);
            return securityProfileProvider.determineSecurityProfile(messagingWithSecurityProfileMetadata.getSecurityProfileMetadata());
        } catch (final SOAPException e) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                    .message("Could not read the response to determine its security profile")
                    .cause(e)
                    .mshRole(MSHRole.SENDING)
                    .build();
        }
    }

    protected abstract SOAPMessage createSOAPMessage(final UserMessage userMessage, LegConfiguration legConfiguration) throws EbMS3Exception;

    protected abstract DomibusLogger getLog();
}
