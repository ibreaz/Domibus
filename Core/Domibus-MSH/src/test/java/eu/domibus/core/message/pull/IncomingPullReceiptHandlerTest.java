package eu.domibus.core.message.pull;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.reliability.ReliabilityException;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityMatcher;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.SoapUtil;
import org.apache.commons.lang3.RandomUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.SOAPMessage;

import static org.mockito.Mockito.*;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class IncomingPullReceiptHandlerTest {

    @InjectMocks
    IncomingPullReceiptHandler incomingPullReceiptHandler;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    EbMS3MessageBuilder messageBuilder;

    @Mock
    ResponseHandler responseHandler;

    @Mock
    ReliabilityChecker reliabilityChecker;

    @Mock
    ReliabilityMatcher pullReceiptMatcher;

    @Mock
    PullMessageService pullMessageService;

    @Mock
    SoapUtil soapUtil;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    PartInfoDao partInfoDao;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void testHandlePullRequestReceiptHappyFlow(@Mock final SOAPMessage request,
            @Mock final UserMessage userMessage,
            @Mock final MessageExchangeConfiguration messageConfiguration,
            @Mock final PullRequestResult pullRequestResult,
            @Mock final MessagingLock messagingLock,
            @Mock final SOAPMessage soapMessage,
            @Mock final LegConfiguration legConfiguration,
            @Mock ResponseResult responseResult) throws EbMS3Exception {
        final String messageId = "12345";
        final UserMessageLog userMessageLog = new UserMessageLog();
        MessageStatusEntity messageStatus = new MessageStatusEntity();
        messageStatus.setMessageStatus(MessageStatus.WAITING_FOR_RECEIPT);
        userMessageLog.setMessageStatus(messageStatus);
        userMessageLog.setProcessingType(ProcessingType.PULL);
        when(userMessageDao.findByEntityId(userMessageLog.getEntityId())).thenReturn(userMessage);
        when(pullMessageService.getLock(messageId)).thenReturn(messagingLock);
        when(messagingLock.getMessageState()).thenReturn(MessageState.WAITING);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PULL)).thenReturn(messageConfiguration);
        when(responseHandler.verifyResponse(request, messageId)).thenReturn(responseResult);
        when(responseResult.getResponseStatus()).thenReturn(ResponseHandler.ResponseStatus.WARNING);
        when(reliabilityChecker.check(soapMessage, request, responseResult, legConfiguration.getReliability(), pullReceiptMatcher)).thenReturn(ReliabilityChecker.CheckResult.OK);
        when(pullMessageService.updatePullMessageAfterIncomingReceipt(ReliabilityChecker.CheckResult.OK, ResponseHandler.ResponseStatus.WARNING, responseResult, request, userMessageLog, legConfiguration, userMessage)).thenReturn(pullRequestResult);

        incomingPullReceiptHandler.handlePullRequestReceipt(request, messageId, userMessageLog);
        verify(pModeProvider).findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PULL);
        verify(pModeProvider).getLegConfigurationByName(anyString());
        verify(responseHandler).verifyResponse(request, messageId);
        verify(pullMessageService).updatePullMessageAfterIncomingReceipt(ReliabilityChecker.CheckResult.OK, ResponseHandler.ResponseStatus.WARNING, responseResult, request, userMessageLog, legConfiguration, userMessage);
        verify(pullMessageService).releaseLockAfterReceipt(pullRequestResult);

    }


    @Test
    public void testHandlePullRequestReceiptWithEbmsException(@Mock final SOAPMessage request,
            @Mock final UserMessage userMessage,
            @Mock final PullRequestResult pullRequestResult,
            @Mock final MessagingLock messagingLock,
            @Mock final LegConfiguration legConfiguration) throws EbMS3Exception {
        final String messageId = "12345";
        final UserMessageLog userMessageLog = new UserMessageLog();
        MessageStatusEntity messageStatus = new MessageStatusEntity();
        messageStatus.setMessageStatus(MessageStatus.WAITING_FOR_RECEIPT);
        userMessageLog.setMessageStatus(messageStatus);
        userMessageLog.setProcessingType(ProcessingType.PULL);
        ;
        when(userMessageDao.findByEntityId(userMessageLog.getEntityId())).thenReturn(userMessage);
        when(pullMessageService.getLock(messageId)).thenReturn(messagingLock);
        when(messagingLock.getMessageState()).thenReturn(MessageState.WAITING);
        when(incomingPullReceiptHandler.getSoapMessage(messageId, any(), any())).thenThrow(EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0001)
                .message("Payload in body must be valid XML")
                .refToMessageId(messageId)
                .build());

        incomingPullReceiptHandler.handlePullRequestReceipt(request, messageId, userMessageLog);
        verify(pullMessageService).updatePullMessageAfterIncomingReceipt(ReliabilityChecker.CheckResult.PULL_FAILED, null, null, request, userMessageLog, legConfiguration, userMessage);
        verify(pullMessageService).releaseLockAfterReceipt(pullRequestResult);

    }


    @Test
    public void testHandlePullRequestReceiptWithReliabilityException(@Mock final SOAPMessage request,
            @Mock final UserMessage userMessage,
            @Mock final SOAPMessage soapMessage,
            @Mock final PullRequestResult pullRequestResult,
            @Mock final MessagingLock messagingLock,
            @Mock final LegConfiguration legConfiguration) throws EbMS3Exception {
        final String messageId = "12345";
        final UserMessageLog userMessageLog = new UserMessageLog();
        MessageStatusEntity messageStatus = new MessageStatusEntity();
        messageStatus.setMessageStatus(MessageStatus.WAITING_FOR_RECEIPT);
        userMessageLog.setMessageStatus(messageStatus);
        userMessageLog.setProcessingType(ProcessingType.PULL);
        userMessageLog.setEntityId(RandomUtils.nextLong());
        when(userMessageDao.findByEntityId(userMessageLog.getEntityId())).thenReturn(userMessage);
        when(messagingLock.getMessageState()).thenReturn(MessageState.WAITING);
        when(incomingPullReceiptHandler.getSoapMessage(messageId, any(), any())).thenThrow(new ReliabilityException(DomibusCoreErrorCode.DOM_004, "test"));
        when(messageBuilder.getSoapMessage(any(EbMS3Exception.class))).thenReturn(soapMessage);

        SOAPMessage response = incomingPullReceiptHandler.handlePullRequestReceipt(request, messageId, userMessageLog);
        Assertions.assertNotNull(response);
        verify(pullMessageService).updatePullMessageAfterIncomingReceipt(ReliabilityChecker.CheckResult.PULL_FAILED, null, null, request, userMessageLog, legConfiguration, userMessage);
        verify(pullMessageService).releaseLockAfterReceipt(pullRequestResult);

    }
}
