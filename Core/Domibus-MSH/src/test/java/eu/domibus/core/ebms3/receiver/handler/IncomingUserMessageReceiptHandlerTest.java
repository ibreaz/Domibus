package eu.domibus.core.ebms3.receiver.handler;

import eu.domibus.api.model.*;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.pull.IncomingPullReceiptHandler;
import eu.domibus.core.message.pull.MessagingLock;
import eu.domibus.core.message.pull.PullRequestResult;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityDTO;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.test.common.UserMessageSampleUtil;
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

/**
 * @author François Gautier
 * @since 4.2
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "TestMethodWithIncorrectSignature"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class IncomingUserMessageReceiptHandlerTest {

    @InjectMocks
    IncomingUserMessageReceiptHandler incomingUserMessageReceiptHandler;

    @Mock
    ReliabilityService reliabilityService;
    @Mock
    ReliabilityChecker reliabilityChecker;
    @Mock
    UserMessageLogDao userMessageLogDao;
    @Mock
    EbMS3MessageBuilder messageBuilder;
    @Mock
    ResponseHandler responseHandler;
    @Mock
    PModeProvider pModeProvider;
    @Mock
    UserMessageDao userMessageDao;
    @Mock
    Ebms3Converter ebms3Converter;
    @Mock
    PartInfoDao partInfoDao;
    @Mock
    IncomingPullReceiptHandler incomingPullReceiptHandler;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testHandleUserMessageReceipt_HappyFlow(@Mock final SOAPMessage request,
            @Mock final SignalMessage signalMessage,
            @Mock final PullRequestResult pullRequestResult,
            @Mock final MessagingLock messagingLock,
            @Mock final SOAPMessage soapMessage,
            @Mock final Reliability reliability,
            @Mock ResponseResult responseResult) throws EbMS3Exception {
        final String messageId = "12345";
        final String pModeKey = "pmodeKey";
        UserMessage userMessage = UserMessageSampleUtil.createUserMessage();

        final UserMessageLog userMessageLog = new UserMessageLog();
        MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(MessageStatus.WAITING_FOR_RECEIPT);
        userMessageLog.setMessageStatus(messageStatusEntity);
        userMessageLog.setUserMessage(userMessage);
        userMessageLog.setProcessingType(ProcessingType.PUSH);
        userMessageLog.setEntityId(12345L);
        final LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setName("leg");
        final MessageExchangeConfiguration messageConfiguration = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "leg");
        when(userMessageDao.findByEntityId(userMessageLog.getEntityId())).thenReturn(userMessage);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(messageConfiguration);
        when(pModeProvider.getLegConfiguration(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(legConfiguration);
        when(responseHandler.verifyResponse(request, messageId)).thenReturn(responseResult);
        when(incomingUserMessageReceiptHandler.getSourceMessageReliability()).thenReturn(reliability);
        when(incomingUserMessageReceiptHandler.getSoapMessage(legConfiguration, userMessage)).thenReturn(soapMessage);
        when(reliabilityChecker.check(soapMessage, request, responseResult, reliability)).thenReturn(ReliabilityChecker.CheckResult.OK);
        when(userMessageDao.findByEntityId(userMessageLog.getEntityId())).thenReturn(userMessage);

        incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, messageId, userMessageLog);
        verify(reliabilityService).handleReliability(any(ReliabilityDTO.class));

    }

    @Test
    public void testHandleUserMessageReceipt_Exception(@Mock final SOAPMessage request,
            @Mock final SignalMessage signalMessage,
            @Mock final PullRequestResult pullRequestResult,
            @Mock final MessagingLock messagingLock,
            @Mock final SOAPMessage soapMessage,
            @Mock final Reliability reliability,
            @Mock ResponseResult responseResult) throws EbMS3Exception {
        final String messageId = "12345";
        final String pModeKey = "pmodeKey";
        UserMessage userMessage = UserMessageSampleUtil.createUserMessage();
        final UserMessageLog userMessageLog = new UserMessageLog();
        MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(MessageStatus.WAITING_FOR_RECEIPT);
        userMessageLog.setMessageStatus(messageStatusEntity);
        userMessageLog.setUserMessage(userMessage);
        userMessageLog.setProcessingType(ProcessingType.PUSH);
        userMessageLog.setEntityId(12345L);
        final LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setName("leg");
        final MessageExchangeConfiguration messageConfiguration = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "leg");
        when(userMessageDao.findByEntityId(userMessageLog.getEntityId())).thenReturn(userMessage);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(messageConfiguration);
        when(pModeProvider.getLegConfiguration(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(legConfiguration);
        when(responseHandler.verifyResponse(request, messageId)).thenThrow(EbMS3ExceptionBuilder
                .getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0001)
                .message("Mock Error")
                .refToMessageId(messageId)
                .build());
        when(incomingUserMessageReceiptHandler.getSoapMessage(legConfiguration, userMessage)).thenReturn(soapMessage);

        incomingUserMessageReceiptHandler.handlePushUserMessageReceipt(request, messageId, userMessageLog);
        verify(reliabilityService).handleReliability(any(ReliabilityDTO.class));

        verify(reliabilityChecker).handleEbms3Exception(any(EbMS3Exception.class), eq(userMessage));

        verify(reliabilityChecker).handleEbms3Exception(any(EbMS3Exception.class), eq(userMessage));

    }
}
