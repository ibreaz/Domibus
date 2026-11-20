package eu.domibus.core.plugin.handler;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.*;
import eu.domibus.api.payload.AsyncPayloadDownloadService;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.generator.id.MessageIdGenerator;
import eu.domibus.core.jms.recovery.JmsPostCommitException;
import eu.domibus.core.jms.recovery.JmsRecoveryCapture;
import eu.domibus.core.jms.recovery.JmsRecoveryService;
import eu.domibus.core.message.*;
import eu.domibus.core.message.dictionary.MpcDictionaryService;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.message.splitandjoin.SplitAndJoinConfigurationService;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.plugin.transformer.SubmissionAS4Transformer;
import eu.domibus.core.pmode.PModeDefaultService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitResult;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jms.connection.SynchedLocalTransactionFailedException;

import javax.jms.JMSException;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Verifies JMS recovery integration during message submission.
 */
class MessageSubmitterJmsRecoveryTest {

    @Test
    void persistSentMessageWithJmsRecoveryBindsJmsRecoveryCaptureToCurrentTransaction() {
        UserMessageDefaultService userMessageService = mock(UserMessageDefaultService.class);
        PModeDefaultService pModeDefaultService = mock(PModeDefaultService.class);
        MessagingService messagingService = mock(MessagingService.class);
        UserMessageLogDefaultService userMessageLogService = mock(UserMessageLogDefaultService.class);
        JmsRecoveryCapture jmsRecoveryCapture = mock(JmsRecoveryCapture.class);

        MessageSubmitterHelper helper = new MessageSubmitterHelper(
                userMessageService,
                pModeDefaultService,
                messagingService,
                userMessageLogService,
                mock(PullMessageService.class),
                mock(MpcDictionaryService.class),
                mock(MpcService.class),
                mock(DomibusPropertyProvider.class),
                mock(MessageExchangeService.class),
                mock(PartInfoService.class),
                mock(DomibusPayloadManagerSpiProviderImpl.class),
                mock(PModeProvider.class),
                mock(BackendMessageValidator.class),
                mock(UserMessageValidatorSpiService.class),
                jmsRecoveryCapture
        );

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("msg-001@domibus.eu");
        userMessage.setSourceMessage(false);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        UserMessageLog userMessageLog = new UserMessageLog();
        List<PartInfo> partInfos = List.of();

        when(pModeDefaultService.getNotificationStatus(legConfiguration)).thenReturn(NotificationStatus.REQUIRED);
        when(userMessageLogService.save(
                same(legConfiguration),
                same(userMessage),
                eq(MessageStatus.SEND_ENQUEUED.toString()),
                eq(NotificationStatus.REQUIRED.toString()),
                eq(MSHRole.SENDING.toString()),
                eq(ProcessingType.PUSH),
                eq(2),
                eq("backendWSPlugin"),
                eq(Boolean.TRUE),
                isNull()
        )).thenReturn(userMessageLog);

        helper.persistSentMessageWithJmsRecovery(
                userMessage,
                MessageStatus.SEND_ENQUEUED,
                partInfos,
                ProcessingType.PUSH,
                legConfiguration,
                "backendWSPlugin",
                Boolean.TRUE,
                null
        );

        InOrder inOrder = inOrder(jmsRecoveryCapture, messagingService, userMessageLogService, userMessageService);
        inOrder.verify(jmsRecoveryCapture).bindToCurrentTransaction();
        inOrder.verify(messagingService).saveUserMessageAndPayloads(userMessage, partInfos, MSHRole.SENDING);
        inOrder.verify(userMessageLogService).save(
                same(legConfiguration),
                same(userMessage),
                eq(MessageStatus.SEND_ENQUEUED.toString()),
                eq(NotificationStatus.REQUIRED.toString()),
                eq(MSHRole.SENDING.toString()),
                eq(ProcessingType.PUSH),
                eq(2),
                eq("backendWSPlugin"),
                eq(Boolean.TRUE),
                isNull()
        );
        inOrder.verify(userMessageService).scheduleSending(userMessage, userMessageLog);
    }

    @Test
    void persistSentMessageDoesNotBindJmsRecoveryCapture() {
        UserMessageDefaultService userMessageService = mock(UserMessageDefaultService.class);
        PModeDefaultService pModeDefaultService = mock(PModeDefaultService.class);
        MessagingService messagingService = mock(MessagingService.class);
        UserMessageLogDefaultService userMessageLogService = mock(UserMessageLogDefaultService.class);
        JmsRecoveryCapture jmsRecoveryCapture = mock(JmsRecoveryCapture.class);

        MessageSubmitterHelper helper = new MessageSubmitterHelper(
                userMessageService,
                pModeDefaultService,
                messagingService,
                userMessageLogService,
                mock(PullMessageService.class),
                mock(MpcDictionaryService.class),
                mock(MpcService.class),
                mock(DomibusPropertyProvider.class),
                mock(MessageExchangeService.class),
                mock(PartInfoService.class),
                mock(DomibusPayloadManagerSpiProviderImpl.class),
                mock(PModeProvider.class),
                mock(BackendMessageValidator.class),
                mock(UserMessageValidatorSpiService.class),
                jmsRecoveryCapture
        );

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("msg-direct@domibus.eu");
        userMessage.setSourceMessage(false);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        UserMessageLog userMessageLog = new UserMessageLog();
        List<PartInfo> partInfos = List.of();

        when(pModeDefaultService.getNotificationStatus(legConfiguration)).thenReturn(NotificationStatus.REQUIRED);
        when(userMessageLogService.save(
                same(legConfiguration),
                same(userMessage),
                eq(MessageStatus.SEND_ENQUEUED.toString()),
                eq(NotificationStatus.REQUIRED.toString()),
                eq(MSHRole.SENDING.toString()),
                eq(ProcessingType.PUSH),
                eq(2),
                eq("backendWSPlugin"),
                eq(Boolean.TRUE),
                isNull()
        )).thenReturn(userMessageLog);

        helper.persistSentMessage(
                userMessage,
                MessageStatus.SEND_ENQUEUED,
                partInfos,
                ProcessingType.PUSH,
                legConfiguration,
                "backendWSPlugin",
                Boolean.TRUE,
                null
        );

        verifyNoInteractions(jmsRecoveryCapture);
        InOrder inOrder = inOrder(messagingService, userMessageLogService, userMessageService);
        inOrder.verify(messagingService).saveUserMessageAndPayloads(userMessage, partInfos, MSHRole.SENDING);
        inOrder.verify(userMessageLogService).save(
                same(legConfiguration),
                same(userMessage),
                eq(MessageStatus.SEND_ENQUEUED.toString()),
                eq(NotificationStatus.REQUIRED.toString()),
                eq(MSHRole.SENDING.toString()),
                eq(ProcessingType.PUSH),
                eq(2),
                eq("backendWSPlugin"),
                eq(Boolean.TRUE),
                isNull()
        );
        inOrder.verify(userMessageService).scheduleSending(userMessage, userMessageLog);
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitMessagePreservesCommittedSubmissionWhenPostCommitJmsFailureIsHandledByRecovery() throws Exception {
        AuthUtils authUtils = mock(AuthUtils.class);
        SplitAndJoinConfigurationService splitAndJoinConfigurationService = mock(SplitAndJoinConfigurationService.class);
        PModeDefaultService pModeDefaultService = mock(PModeDefaultService.class);
        SubmissionAS4Transformer transformer = mock(SubmissionAS4Transformer.class);
        MessagingService messagingService = mock(MessagingService.class);
        UserMessageLogDefaultService userMessageLogService = mock(UserMessageLogDefaultService.class);
        DomibusPayloadManagerSpiProviderImpl payloadManagerSpiProvider = mock(DomibusPayloadManagerSpiProviderImpl.class);
        ErrorLogService errorLogService = mock(ErrorLogService.class);
        PModeProvider pModeProvider = mock(PModeProvider.class);
        MessageIdGenerator messageIdGenerator = mock(MessageIdGenerator.class);
        BackendMessageValidator backendMessageValidator = mock(BackendMessageValidator.class);
        MessageExchangeService messageExchangeService = mock(MessageExchangeService.class);
        MessageFragmentDao messageFragmentDao = mock(MessageFragmentDao.class);
        UserMessageValidatorSpiService userMessageValidatorSpiService = mock(UserMessageValidatorSpiService.class);
        UserMessageSecurityService userMessageSecurityService = mock(UserMessageSecurityService.class);
        PartInfoService partInfoService = mock(PartInfoService.class);
        MessageSubmitterHelper messageSubmitterHelper = mock(MessageSubmitterHelper.class);
        TestMessageValidator testMessageValidator = mock(TestMessageValidator.class);
        BackendConnectorService backendConnectorService = mock(BackendConnectorService.class);
        DomibusPropertyProvider domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        AsyncPayloadDownloadService asyncPayloadDownloadService = mock(AsyncPayloadDownloadService.class);
        JmsRecoveryService jmsRecoveryService = mock(JmsRecoveryService.class);

        MessageSubmitterImpl messageSubmitter = new MessageSubmitterImpl(
                authUtils,
                splitAndJoinConfigurationService,
                pModeDefaultService,
                transformer,
                messagingService,
                userMessageLogService,
                payloadManagerSpiProvider,
                errorLogService,
                pModeProvider,
                messageIdGenerator,
                backendMessageValidator,
                messageExchangeService,
                messageFragmentDao,
                userMessageValidatorSpiService,
                userMessageSecurityService,
                partInfoService,
                messageSubmitterHelper,
                testMessageValidator,
                backendConnectorService,
                domibusPropertyProvider,
                asyncPayloadDownloadService,
                jmsRecoveryService
        );

        String messageId = "msg-post-commit@domibus.eu";
        String backendName = "backendWSPlugin";
        Submission submission = new Submission();
        submission.setMessageId(messageId);
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setEntityId(42L);
        List<PartInfo> partInfos = List.of();
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("agreement", "blue", "red", "service", "action", "leg");

        when(backendConnectorService.isBackendConnectorEnabled(backendName)).thenReturn(true);
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(true);
        when(transformer.transformFromSubmission(submission)).thenReturn(userMessage);
        when(transformer.generatePartInfoList(submission)).thenReturn(partInfos);
        when(pModeProvider.findProcessingType(userMessage)).thenReturn(ProcessingType.PUSH);
        when(messageSubmitterHelper.determineInitialStatus(submission, partInfos, ProcessingType.PUSH)).thenReturn(MessageStatus.SEND_ENQUEUED);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        when(splitAndJoinConfigurationService.useSplitAndJoin(legConfiguration)).thenReturn(false);
        when(testMessageValidator.checkTestMessage(any(), any())).thenReturn(false);

        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(messageSubmitterHelper).executeSaveMessage(any(Runnable.class), eq(backendName), eq(messageId), same(legConfiguration), eq(partInfos));

        doAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            Consumer<JmsPostCommitException> failureHandler = invocation.getArgument(2, Consumer.class);
            failureHandler.accept(new JmsPostCommitException(
                    new SynchedLocalTransactionFailedException("Local JMS transaction failed to commit", new JMSException("Simulated failover")),
                    true));
            return null;
        }).when(jmsRecoveryService).executeWithJmsRecovery(eq(messageId), any(Runnable.class), any());

        MessageSubmitResult result = messageSubmitter.submitMessage(submission, backendName);

        assertNotNull(result);
        assertEquals(messageId, result.getAs4MessageId());
        assertEquals(42L, result.getMessageEntityId());
        assertEquals(eu.domibus.common.MessageStatus.SEND_ENQUEUED, result.getMessageStatus());
        InOrder inOrder = inOrder(messagingService, jmsRecoveryService, messageSubmitterHelper, asyncPayloadDownloadService);
        inOrder.verify(messagingService).storeMessagePayloads(userMessage, partInfos, MSHRole.SENDING, legConfiguration, backendName);
        inOrder.verify(jmsRecoveryService).executeWithJmsRecovery(eq(messageId), any(Runnable.class), any());
        inOrder.verify(messageSubmitterHelper).persistSentMessageWithJmsRecovery(userMessage, MessageStatus.SEND_ENQUEUED, partInfos, ProcessingType.PUSH, legConfiguration, backendName, null, null);
        inOrder.verify(asyncPayloadDownloadService).schedulePayloadsDownload(userMessage, partInfos, false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitMessageRethrowsPostCommitExceptionWhenJmsRecoveryBatchWasNotPersisted() throws Exception {
        AuthUtils authUtils = mock(AuthUtils.class);
        SplitAndJoinConfigurationService splitAndJoinConfigurationService = mock(SplitAndJoinConfigurationService.class);
        PModeDefaultService pModeDefaultService = mock(PModeDefaultService.class);
        SubmissionAS4Transformer transformer = mock(SubmissionAS4Transformer.class);
        MessagingService messagingService = mock(MessagingService.class);
        UserMessageLogDefaultService userMessageLogService = mock(UserMessageLogDefaultService.class);
        DomibusPayloadManagerSpiProviderImpl payloadManagerSpiProvider = mock(DomibusPayloadManagerSpiProviderImpl.class);
        ErrorLogService errorLogService = mock(ErrorLogService.class);
        PModeProvider pModeProvider = mock(PModeProvider.class);
        MessageIdGenerator messageIdGenerator = mock(MessageIdGenerator.class);
        BackendMessageValidator backendMessageValidator = mock(BackendMessageValidator.class);
        MessageExchangeService messageExchangeService = mock(MessageExchangeService.class);
        MessageFragmentDao messageFragmentDao = mock(MessageFragmentDao.class);
        UserMessageValidatorSpiService userMessageValidatorSpiService = mock(UserMessageValidatorSpiService.class);
        UserMessageSecurityService userMessageSecurityService = mock(UserMessageSecurityService.class);
        PartInfoService partInfoService = mock(PartInfoService.class);
        MessageSubmitterHelper messageSubmitterHelper = mock(MessageSubmitterHelper.class);
        TestMessageValidator testMessageValidator = mock(TestMessageValidator.class);
        BackendConnectorService backendConnectorService = mock(BackendConnectorService.class);
        DomibusPropertyProvider domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        AsyncPayloadDownloadService asyncPayloadDownloadService = mock(AsyncPayloadDownloadService.class);
        JmsRecoveryService jmsRecoveryService = mock(JmsRecoveryService.class);

        MessageSubmitterImpl messageSubmitter = new MessageSubmitterImpl(
                authUtils,
                splitAndJoinConfigurationService,
                pModeDefaultService,
                transformer,
                messagingService,
                userMessageLogService,
                payloadManagerSpiProvider,
                errorLogService,
                pModeProvider,
                messageIdGenerator,
                backendMessageValidator,
                messageExchangeService,
                messageFragmentDao,
                userMessageValidatorSpiService,
                userMessageSecurityService,
                partInfoService,
                messageSubmitterHelper,
                testMessageValidator,
                backendConnectorService,
                domibusPropertyProvider,
                asyncPayloadDownloadService,
                jmsRecoveryService
        );

        String messageId = "msg-unrecovered@domibus.eu";
        String backendName = "backendWSPlugin";
        Submission submission = new Submission();
        submission.setMessageId(messageId);
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setEntityId(43L);
        List<PartInfo> partInfos = List.of();
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("agreement", "blue", "red", "service", "action", "leg");
        JmsPostCommitException unpersistedFailure = new JmsPostCommitException(
                new SynchedLocalTransactionFailedException("Local JMS transaction failed to commit", new JMSException("Simulated failover")),
                false);

        when(backendConnectorService.isBackendConnectorEnabled(backendName)).thenReturn(true);
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(true);
        when(transformer.transformFromSubmission(submission)).thenReturn(userMessage);
        when(transformer.generatePartInfoList(submission)).thenReturn(partInfos);
        when(pModeProvider.findProcessingType(userMessage)).thenReturn(ProcessingType.PUSH);
        when(messageSubmitterHelper.determineInitialStatus(submission, partInfos, ProcessingType.PUSH)).thenReturn(MessageStatus.SEND_ENQUEUED);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        when(splitAndJoinConfigurationService.useSplitAndJoin(legConfiguration)).thenReturn(false);
        when(testMessageValidator.checkTestMessage(any(), any())).thenReturn(false);

        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(messageSubmitterHelper).executeSaveMessage(any(Runnable.class), eq(backendName), eq(messageId), same(legConfiguration), eq(partInfos));

        doAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            Consumer<JmsPostCommitException> failureHandler = invocation.getArgument(2, Consumer.class);
            failureHandler.accept(unpersistedFailure);
            return null;
        }).when(jmsRecoveryService).executeWithJmsRecovery(eq(messageId), any(Runnable.class), any());

        JmsPostCommitException thrown = assertThrows(JmsPostCommitException.class,
                () -> messageSubmitter.submitMessage(submission, backendName));

        assertSame(unpersistedFailure, thrown);
        verify(messageSubmitterHelper).persistSentMessageWithJmsRecovery(userMessage, MessageStatus.SEND_ENQUEUED, partInfos, ProcessingType.PUSH, legConfiguration, backendName, null, null);
        verify(asyncPayloadDownloadService, never()).schedulePayloadsDownload(any(), any(), anyBoolean());
    }

    @Test
    void submitMessagePreservesOuterJmsRecoveryScopeWhenCaptureScopeIsAlreadyOpen() throws Exception {
        AuthUtils authUtils = mock(AuthUtils.class);
        SplitAndJoinConfigurationService splitAndJoinConfigurationService = mock(SplitAndJoinConfigurationService.class);
        PModeDefaultService pModeDefaultService = mock(PModeDefaultService.class);
        SubmissionAS4Transformer transformer = mock(SubmissionAS4Transformer.class);
        MessagingService messagingService = mock(MessagingService.class);
        UserMessageLogDefaultService userMessageLogService = mock(UserMessageLogDefaultService.class);
        DomibusPayloadManagerSpiProviderImpl payloadManagerSpiProvider = mock(DomibusPayloadManagerSpiProviderImpl.class);
        ErrorLogService errorLogService = mock(ErrorLogService.class);
        PModeProvider pModeProvider = mock(PModeProvider.class);
        MessageIdGenerator messageIdGenerator = mock(MessageIdGenerator.class);
        BackendMessageValidator backendMessageValidator = mock(BackendMessageValidator.class);
        MessageExchangeService messageExchangeService = mock(MessageExchangeService.class);
        MessageFragmentDao messageFragmentDao = mock(MessageFragmentDao.class);
        UserMessageValidatorSpiService userMessageValidatorSpiService = mock(UserMessageValidatorSpiService.class);
        UserMessageSecurityService userMessageSecurityService = mock(UserMessageSecurityService.class);
        PartInfoService partInfoService = mock(PartInfoService.class);
        MessageSubmitterHelper messageSubmitterHelper = mock(MessageSubmitterHelper.class);
        TestMessageValidator testMessageValidator = mock(TestMessageValidator.class);
        BackendConnectorService backendConnectorService = mock(BackendConnectorService.class);
        DomibusPropertyProvider domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        AsyncPayloadDownloadService asyncPayloadDownloadService = mock(AsyncPayloadDownloadService.class);
        JmsRecoveryService jmsRecoveryService = mock(JmsRecoveryService.class);

        MessageSubmitterImpl messageSubmitter = new MessageSubmitterImpl(
                authUtils,
                splitAndJoinConfigurationService,
                pModeDefaultService,
                transformer,
                messagingService,
                userMessageLogService,
                payloadManagerSpiProvider,
                errorLogService,
                pModeProvider,
                messageIdGenerator,
                backendMessageValidator,
                messageExchangeService,
                messageFragmentDao,
                userMessageValidatorSpiService,
                userMessageSecurityService,
                partInfoService,
                messageSubmitterHelper,
                testMessageValidator,
                backendConnectorService,
                domibusPropertyProvider,
                asyncPayloadDownloadService,
                jmsRecoveryService
        );

        String messageId = "msg-nested@domibus.eu";
        String backendName = "backendWSPlugin";
        Submission submission = new Submission();
        submission.setMessageId(messageId);
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setEntityId(84L);
        List<PartInfo> partInfos = List.of();
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("agreement", "blue", "red", "service", "action", "leg");

        when(backendConnectorService.isBackendConnectorEnabled(backendName)).thenReturn(true);
        when(authUtils.isUnsecureLoginAllowed()).thenReturn(true);
        when(transformer.transformFromSubmission(submission)).thenReturn(userMessage);
        when(transformer.generatePartInfoList(submission)).thenReturn(partInfos);
        when(pModeProvider.findProcessingType(userMessage)).thenReturn(ProcessingType.PUSH);
        when(messageSubmitterHelper.determineInitialStatus(submission, partInfos, ProcessingType.PUSH)).thenReturn(MessageStatus.SEND_ENQUEUED);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        when(splitAndJoinConfigurationService.useSplitAndJoin(legConfiguration)).thenReturn(false);
        when(testMessageValidator.checkTestMessage(any(), any())).thenReturn(false);
        when(jmsRecoveryService.isCaptureScopeOpen()).thenReturn(true);

        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(messageSubmitterHelper).executeSaveMessage(any(Runnable.class), eq(backendName), eq(messageId), same(legConfiguration), eq(partInfos));

        MessageSubmitResult result = messageSubmitter.submitMessage(submission, backendName);

        assertNotNull(result);
        assertEquals(messageId, result.getAs4MessageId());
        assertEquals(84L, result.getMessageEntityId());
        assertEquals(eu.domibus.common.MessageStatus.SEND_ENQUEUED, result.getMessageStatus());
        verify(jmsRecoveryService, never()).executeWithJmsRecovery(any(), any(), any());
        verify(jmsRecoveryService, never()).executeWithJmsRecovery(any(), any());
        verify(messageSubmitterHelper, never()).persistSentMessageWithJmsRecovery(any(), any(), any(), any(), any(), any(), any(), any());
        InOrder inOrder = inOrder(messagingService, jmsRecoveryService, messageSubmitterHelper, asyncPayloadDownloadService);
        inOrder.verify(messagingService).storeMessagePayloads(userMessage, partInfos, MSHRole.SENDING, legConfiguration, backendName);
        inOrder.verify(jmsRecoveryService).isCaptureScopeOpen();
        inOrder.verify(messageSubmitterHelper).persistSentMessage(userMessage, MessageStatus.SEND_ENQUEUED, partInfos, ProcessingType.PUSH, legConfiguration, backendName, null, null);
        inOrder.verify(asyncPayloadDownloadService).schedulePayloadsDownload(userMessage, partInfos, false);
    }
}
