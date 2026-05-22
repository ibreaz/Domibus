package eu.domibus.core.message;

import eu.domibus.api.ebms3.Ebms3Constants;
import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.api.model.*;
import eu.domibus.api.model.splitandjoin.MessageFragmentEntity;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.generator.id.MessageIdGenerator;
import eu.domibus.core.message.compression.CompressionException;
import eu.domibus.core.message.dictionary.MpcDictionaryService;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.splitandjoin.SplitAndJoinConfigurationService;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.plugin.handler.BackendMessageValidator;
import eu.domibus.core.plugin.handler.MessageSubmitterHelper;
import eu.domibus.core.plugin.handler.MessageSubmitterImpl;
import eu.domibus.core.plugin.transformer.SubmissionAS4Transformer;
import eu.domibus.core.pmode.PModeDefaultService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryHelper;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.DuplicateMessageException;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.plugin.Submission;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.util.ArrayList;
import java.util.UUID;

import static eu.domibus.test.common.UserMessageSampleUtil.createUserMessage;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@SuppressWarnings({"ResultOfMethodCallIgnored", "DataFlowIssue"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
class MessageSubmitterImplTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSubmitterImplTest.class);
    private static final String BACKEND = "backend";

    private static final String MESS_ID = UUID.randomUUID().toString();

    private static final String GREEN = "green_gw";
    private static final String RED = "red_gw";
    private static final String BLUE = "blue_gw";
    private static final String AGREEMENT = "";
    private static final String SERVICE = "testService1";
    private static final String ACTION = "TC2Leg1";
    private static final String LEG = "pushTestcase1tc2Action";


    @InjectMocks
    private MessageSubmitterImpl messageSubmitterImpl;

    @Mock
    protected DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Mock
    private PModeDefaultService pModeDefaultService;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private MessageExchangeService messageExchangeService;

    @Mock
    private SubmissionAS4Transformer transformer;

    @Mock
    private MessagingService messagingService;

    @Mock
    private SignalMessageDao signalMessageDao;

    @Mock
    private UserMessageLogDefaultService userMessageLogService;

    @Mock
    private ErrorLogService errorLogService;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private MessageIdGenerator messageIdGenerator;

    @Mock
    private BackendMessageValidator backendMessageValidator;

    @Mock
    private UserMessageDefaultService userMessageService;

    @Mock
    private MessageFragmentDao messageFragmentDao;

    @Mock
    private MpcDictionaryService mpcDictionaryService;

    @Mock
    private eu.domibus.api.payload.AsyncPayloadDownloadService asyncPayloadDownloadService;

    @Mock
    private PartInfoService partInfoService;

    @Mock
    protected UserMessageValidatorSpiService userMessageValidatorSpiService;

    @Mock
    protected UserMessageSecurityService userMessageSecurityService;

    @Mock
    protected SplitAndJoinConfigurationService splitAndJoinConfigurationService;

    @Mock
    protected MessageSubmitterHelper messageSubmitterHelper;

    @Mock
    protected TestMessageValidator testMessageValidator;

    @Mock
    protected BackendConnectorService backendConnectorService;

    @Mock
    protected UserMessagePayloadService userMessagePayloadService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private MpcService mpcService;

    @Mock
    private DynamicDiscoveryHelper dynamicDiscoveryHelper;

    @Test
    @Disabled("EDELIVERY-16641")
    void testSubmitMessageWithRefIdNOk(@Mock final Submission submission) throws Exception {
        String refToMessageId = "abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656@domibus.eu";

//        new Expectations() {{
//            backendConnectorService.isBackendConnectorEnabled(BACKEND);
//            result = true;
//
//            backendMessageValidator.validateSubmissionSending(submission);
//            result = EbMS3ExceptionBuilder.getInstance()
//                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0008)
//                    .message("RefToMessageId value is too long (over 255 characters)")
//                    .refToMessageId(refToMessageId)
//                    .build();
//        }};
//
//        try {
//            messageSubmitterImpl.submit(submission, BACKEND);
//            Assertions.fail("It should throw " + MessagingProcessingException.class.getCanonicalName());
//        } catch (MessagingProcessingException mpEx) {
//            LOG.debug("MessagingProcessingException catched: " + mpEx.getMessage());
//            assertEquals(ErrorCode.EBMS_0008, mpEx.getEbms3ErrorCode());
//        }
//
//        new FullVerifications() {{
//            authUtils.isUnsecureLoginAllowed();
//            times = 1;
//            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
//            times = 1;
//            errorLogService.createErrorLog((EbMS3Exception) any, MSHRole.SENDING, null);
//            times = 1;
//            domibusPropertyProvider.getBooleanProperty(anyString);
//            times = 1;
//            messageSubmitterHelper.fillMDC(submission);
//            times = 1;
//        }};

    }


    @Test
    @Disabled("EDELIVERY-16641")
    void testVerifyOriginalUserNOk(@Mock final Submission messageData,
            @Mock UserMessage userMessage) throws Exception {

        String originalUser = "mycorner";

        when(backendConnectorService.isBackendConnectorEnabled(BACKEND)).thenReturn(true);

        when(transformer.transformFromSubmission(messageData)).thenReturn(userMessage);

//        when(userMessageSecurityService.checkMessageAuthorizationWithUnsecureLoginAllowed(userMessage, MessageConstants.ORIGINAL_SENDER)).thenThrow(new AuthenticationException("You are not allowed to handle this message. You are authorized as [" + originalUser + "]"));

        try {
            messageSubmitterImpl.submit(messageData, BACKEND);
            Assertions.fail("It should throw AuthenticationException");
        } catch (AuthenticationException ex) {
            LOG.debug("AuthenticationException cought: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("You are not allowed to handle this message. You are authorized as [mycorner]"));
        }

    }

    @Test
    void submitMessageFragmentTest(@Mock UserMessage userMessage,
            @Mock Messaging message,
            @Mock MessageStatusEntity messageStatus,
            @Mock MSHRole mshRole,
            @Mock ObjectFactory ebMS3Of,
            @Mock MessageExchangeConfiguration exchangeConfig,
            @Mock Party to,
            @Mock LegConfiguration legConfiguration) throws EbMS3Exception, MessagingProcessingException {
        String backendName = "backendName";
        String messageId = UUID.randomUUID().toString();
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName(anyString())).thenReturn(legConfiguration);
        when(messageExchangeService.getMessageStatusForProcessingType(ProcessingType.PUSH)).thenReturn(messageStatus);
        when(messageStatus.getMessageStatus()).thenReturn(MessageStatus.SEND_ENQUEUED);

        messageSubmitterImpl.submitMessageFragment(userMessage, new MessageFragmentEntity(), null, backendName);

    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testSubmitDuplicateMessage(@Mock final Submission submission, @Mock UserMessage userMessage) throws Exception {

        when(backendConnectorService.isBackendConnectorEnabled(BACKEND)).thenReturn(true);

//        when(backendMessageValidator.validateSubmissionSending(submission)).thenThrow(new DuplicateMessageException("Message with id [" + MESS_ID + "] already exists. Message identifiers must be unique"));

        try {
            messageSubmitterImpl.submit(submission, BACKEND);
            Assertions.fail("It should throw " + DuplicateMessageException.class.getCanonicalName());
        } catch (DuplicateMessageException ex) {
            LOG.debug("DuplicateMessageException catched: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("already exists. Message identifiers must be unique"));
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testSubmitMessagePModeNOk(@Mock final Submission submission) throws Exception {
        UserMessage userMessage = createUserMessage();

//        new Expectations() {{
//            backendConnectorService.isBackendConnectorEnabled(BACKEND);
//            result = true;
//
//            submission.getProcessingType();
//            result = eu.domibus.plugin.ProcessingType.PUSH;
//
//            transformer.transformFromSubmission(submission);
//            result = userMessage;
//
//            messageIdGenerator.generateMessageId();
//            result = MESS_ID;
//
//            transformer.generatePartInfoList(submission);
//            result = new ArrayList<>();
//
//            pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, null);
//            result = EbMS3ExceptionBuilder.getInstance()
//                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
//                    .message("PMode could not be found. Are PModes configured in the database?")
//                    .refToMessageId(MESS_ID)
//                    .build();
//        }};
//
//        try {
//            messageSubmitterImpl.submit(submission, BACKEND);
//            Assertions.fail("It should throw " + MessagingProcessingException.class.getCanonicalName());
//        } catch (MessagingProcessingException mpEx) {
//            LOG.debug("MessagingProcessingException catched: " + mpEx.getMessage());
//            assertEquals(ErrorCode.EBMS_0010, mpEx.getEbms3ErrorCode());
//            assertTrue(mpEx.getMessage().contains("PMode could not be found. Are PModes configured in the database?"));
//        }
//
//        new Verifications() {{
//            authUtils.isUnsecureLoginAllowed();
//            times = 1;
//            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
//            times = 1;
//            messageIdGenerator.generateMessageId();
//            times = 1;
//            pModeProvider.findUserMessageExchangeContext(withAny(new UserMessage()), MSHRole.SENDING, ProcessingType.PUSH, null, null);
//            times = 1;
//            backendMessageValidator.validateSubmissionSending(submission);
//            times = 1;
//            errorLogService.createErrorLog((EbMS3Exception) any, MSHRole.SENDING, null);
//            times = 1;
//            messageSubmitterHelper.fillMDC(submission);
//            times = 1;
//
//        }};
    }

    private LegConfiguration getLegConfiguration(Mpc mpc) {
        LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setDefaultMpc(mpc);
        legConfiguration.setErrorHandling(new ErrorHandling());
        return legConfiguration;
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void testSubmitMessageWithIdNOk(@Mock final Submission submission) throws Exception {
        String messageId = "abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656abc012f4c-5a31-4759-ad9c-1d12331420656@domibus.eu";

//        new Expectations() {{
//            backendConnectorService.isBackendConnectorEnabled(BACKEND);
//            result = true;
//
//            backendMessageValidator.validateSubmissionSending(submission);
//            result = EbMS3ExceptionBuilder.getInstance()
//                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0008)
//                    .message("MessageId value is too long (over 255 characters)")
//                    .build();
//        }};
//
//        try {
//            messageSubmitterImpl.submit(submission, BACKEND);
//            Assertions.fail("It should throw " + MessagingProcessingException.class.getCanonicalName());
//        } catch (MessagingProcessingException mpEx) {
//            LOG.debug("MessagingProcessingException catched: " + mpEx.getMessage());
//            assertEquals(ErrorCode.EBMS_0008, mpEx.getEbms3ErrorCode());
//        }
//        verify(authUtils).isUnsecureLoginAllowed();
//
//        verify(authUtils).checkHasAdminRoleOrUserRoleWithOriginalUser();
//
//        verify(errorLogService).createErrorLog(any(EbMS3Exception.class), eq(MSHRole.SENDING), isNull());
//
//            errorLogService.createErrorLog((EbMS3Exception) any, MSHRole.SENDING, null);
//            times = 1;
//
//            domibusPropertyProvider.getBooleanProperty(anyString);
//            times = 1;
//
//            messageSubmitterHelper.fillMDC(submission);
//            times = 1;
//        }};

    }

}
