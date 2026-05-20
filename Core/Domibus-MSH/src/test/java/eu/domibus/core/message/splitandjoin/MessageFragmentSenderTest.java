package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.message.SignalMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.UserMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.attempt.MessageAttemptService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.MessageSenderService;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.error.ErrorLogDao;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.*;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageFragmentSenderTest {

    public static final Long ENTITY_ID = 1L;
    @InjectMocks
    MessageFragmentSender messageFragmentSender;

    @Mock
    protected PModeProvider pModeProvider;

    @Mock
    protected SoapUtil soapUtil;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected ErrorLogService errorLogService;

    @Mock
    protected MSHDispatcher mshDispatcher;

    @Mock
    protected EbMS3MessageBuilder messageBuilder;

    @Mock
    protected ReliabilityChecker reliabilityChecker;

    @Mock
    protected ResponseHandler responseHandler;

    @Mock
    protected MessageAttemptService messageAttemptService;

    @Mock
    protected MessageExchangeService messageExchangeService;

    @Mock
    protected PolicyService policyService;

    @Mock
    PModeService pModeService;

    @Mock
    protected ReliabilityService reliabilityService;

    @Mock
    protected UserMessageLogDao userMessageLogDao;

    @Mock
    protected MessageGroupDao messageGroupDao;

    @Mock
    protected ErrorLogDao errorLogDao;

    @Mock
    protected NonRepudiationService nonRepudiationService;

    @Mock
    protected MessageFragmentDao messageFragmentDao;

    @Mock
    protected eu.domibus.api.payload.PartInfoService partInfoService;

    @Mock
    protected PartInfoDao partInfoDao;

    @Mock
    public MshRoleDao mshRoleDao;

    @Mock
    UserMessage userMessage;

    @Mock
    MessageGroupEntity groupEntity;

    @Mock
    protected UserMessageSoapEnvelopeSpiDelegate userMessageSoapEnvelopeSpiDelegate;

    @Mock
    protected UserMessageServiceHelper userMessageServiceHelper;

    @Mock
    MessageSenderService messageSenderService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    SignalMessageSoapEnvelopeSpiDelegate signalMessageSoapEnvelopeSpiDelegate;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Mock
    SmartRetryService smartRetryService;

    @Test
    public void validateBeforeSendingSuccessful() {

        when(userMessage.getEntityId()).thenReturn(ENTITY_ID);

        when(messageGroupDao.findByUserMessageEntityId(ENTITY_ID)).thenReturn(groupEntity);

        messageFragmentSender.validateBeforeSending(userMessage);
    }

    @Test
    public void validateBeforeSendingExpiredGroup() {
        when(userMessage.getEntityId()).thenReturn(ENTITY_ID);
        when(messageGroupDao.findByUserMessageEntityId(ENTITY_ID)).thenReturn(groupEntity);
        when(groupEntity.getExpired()).thenReturn(true);
        Assertions.assertThrows(SplitAndJoinException.class,
                () -> messageFragmentSender.validateBeforeSending(userMessage));
    }

    @Test
    public void validateBeforeSendingRejectedGroup() {

        when(userMessage.getEntityId()).thenReturn(ENTITY_ID);

        when(messageGroupDao.findByUserMessageEntityId(ENTITY_ID)).thenReturn(groupEntity);

        when(groupEntity.getExpired()).thenReturn(false);

        when(groupEntity.getRejected()).thenReturn(true);

        Assertions.assertThrows(SplitAndJoinException.class,
                () -> messageFragmentSender.validateBeforeSending(userMessage));
    }
}
