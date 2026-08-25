package eu.domibus.core.ebms3.sender.retry;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.api.message.attempt.MessageAttemptService;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.ReceptionAwareness;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.scheduler.ReprogrammableService;
import eu.domibus.logging.MDCCleanAspect;
import eu.domibus.logging.MDCKey;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_MESSAGE_EXPIRATION_DELAY;
import static eu.domibus.logging.DomibusLogger.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Reproduces the missing d_messageId in the BUS-034 entries logged when the retry worker expires a message.
 * When the MDC keys are populated inside a method annotated with {@link MDCKey}, the aspect removes them
 * again before the business error is logged.
 *
 * @author maierga
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class RetryExpiredMessageMdcTest {

    private static final String BUS_MESSAGE_SEND_FAILURE_CODE = "BUS-034";

    private static final String MESSAGE_ID_1 = "expired-1@domibus.eu";

    private static final String MESSAGE_ID_2 = "expired-2@domibus.eu";

    private static final String CONVERSATION_ID_1 = "conversation-1";

    private static final long ENTITY_ID_1 = 250101000000000001L;

    private static final long ENTITY_ID_2 = 250101000000000002L;

    private static final int RETRY_TIMEOUT_IN_MINUTES = 1;

    @Mock
    private BackendNotificationService backendNotificationService;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private UserMessageLogDefaultService userMessageLogService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Mock
    private eu.domibus.api.usermessage.UserMessageService userMessageApiService;

    @Mock
    private MessageAttemptService messageAttemptService;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private MessageRetentionDefaultService messageRetentionService;

    @Mock
    private MessageGroupDao messageGroupDao;

    @Mock
    private MessageStatusDao messageStatusDao;

    @Mock
    private ReprogrammableService reprogrammableService;

    @Mock
    private UserMessageDefaultService userMessageService;

    @Mock
    private UserMessageDao userMessageDao;

    private UpdateRetryLoggingService updateRetryLoggingService;

    private RetryDefaultService retryService;

    private LegacyPModeLookup legacyPModeLookup;

    private ListAppender<ILoggingEvent> listAppender;

    private ch.qos.logback.classic.Logger rootLogger;

    private Level originalRootLevel;

    @Before
    public void setUp() {
        MDC.clear();
        startCapturingBusinessErrors();

        when(domibusPropertyProvider.getLongProperty(DOMIBUS_MSH_RETRY_MESSAGE_EXPIRATION_DELAY)).thenReturn(0L);

        updateRetryLoggingService = new UpdateRetryLoggingService(backendNotificationService, userMessageLogDao,
                userMessageLogService, domibusPropertyProvider, rawEnvelopeLogDao, userMessageApiService,
                messageAttemptService, pModeProvider, messageRetentionService, messageGroupDao, messageStatusDao,
                reprogrammableService);

        retryService = withMdcCleanAspect(newRetryDefaultService());
        legacyPModeLookup = withMdcCleanAspect(new LegacyPModeLookup(messageExchangeConfiguration(), legConfiguration()));
    }

    @After
    public void tearDown() {
        rootLogger.detachAppender(listAppender);
        listAppender.stop();
        rootLogger.setLevel(originalRootLevel);
        MDC.clear();
    }

    @Test
    public void logsTheSendFailureWithoutMessageIdWhenTheMdcIsPopulatedOnlyInsideTheAnnotatedMethod() {
        //GIVEN
        UserMessage userMessage = expiredUserMessage(MESSAGE_ID_1, CONVERSATION_ID_1, ENTITY_ID_1);
        UserMessageLog userMessageLog = expiredUserMessageLog(userMessage);

        //WHEN
        LegConfiguration legConfiguration = legacyPModeLookup.findLegConfiguration(userMessage);
        updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);

        //THEN
        List<ILoggingEvent> sendFailures = businessEvents(BUS_MESSAGE_SEND_FAILURE_CODE);
        assertFalse("the expired message must produce at least one BUS-034 entry", sendFailures.isEmpty());
        sendFailures.forEach(event -> assertNull(
                "reproduces the defect: MDCCleanAspect removed d_messageId when findLegConfiguration returned, so BUS-034 is logged without it",
                mdcValue(event, MDC_MESSAGE_ID)));
        sendFailures.forEach(event -> assertEquals(
                "d_conversationId survives because it is not listed in the @MDCKey annotation, which is the signature seen in the reported logs",
                CONVERSATION_ID_1, mdcValue(event, MDC_CONVERSATION_ID)));
    }

    @Test
    public void logsTheSendFailureWithTheMessageIdWhenTheMdcIsPopulatedBeforeTheAnnotatedMethod() {
        //GIVEN
        UserMessage userMessage = expiredUserMessage(MESSAGE_ID_1, CONVERSATION_ID_1, ENTITY_ID_1);
        UserMessageLog userMessageLog = expiredUserMessageLog(userMessage);
        UserMessageDefaultService.setMDCContext(userMessage);

        //WHEN
        LegConfiguration legConfiguration = legacyPModeLookup.findLegConfiguration(userMessage);
        updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);

        //THEN
        List<ILoggingEvent> sendFailures = businessEvents(BUS_MESSAGE_SEND_FAILURE_CODE);
        assertFalse("the expired message must produce at least one BUS-034 entry", sendFailures.isEmpty());
        sendFailures.forEach(event -> assertEquals(
                "the aspect keeps a key that was already present when the annotated method was entered, so the message id survives",
                MESSAGE_ID_1, mdcValue(event, MDC_MESSAGE_ID)));
    }

    @Test
    public void logsTheSendFailureWithTheMessageIdWhenTheMessageIsExpiredByTheRetryService() throws EbMS3Exception {
        //GIVEN
        UserMessage userMessage = expiredUserMessage(MESSAGE_ID_1, CONVERSATION_ID_1, ENTITY_ID_1);
        stubRetryLookups(userMessage, expiredUserMessageLog(userMessage), ENTITY_ID_1);

        //WHEN
        boolean enqueued = retryService.enqueueMessage(ENTITY_ID_1);

        //THEN
        assertFalse("an expired message is not enqueued for another send attempt", enqueued);
        List<ILoggingEvent> sendFailures = businessEvents(BUS_MESSAGE_SEND_FAILURE_CODE);
        assertFalse("the expired message must produce at least one BUS-034 entry", sendFailures.isEmpty());
        sendFailures.forEach(event -> assertEquals(
                "RetryDefaultService.doEnqueueMessage must populate the MDC before the leg configuration lookup, so that BUS-034 carries the message id",
                MESSAGE_ID_1, mdcValue(event, MDC_MESSAGE_ID)));
    }

    @Test
    public void doesNotLeakTheMessageIdBetweenTwoMessagesExpiredInTheSameRetryWorkerRun() throws EbMS3Exception {
        //GIVEN
        UserMessage firstUserMessage = expiredUserMessage(MESSAGE_ID_1, CONVERSATION_ID_1, ENTITY_ID_1);
        UserMessage secondUserMessage = expiredUserMessage(MESSAGE_ID_2, CONVERSATION_ID_1, ENTITY_ID_2);
        stubRetryLookups(firstUserMessage, expiredUserMessageLog(firstUserMessage), ENTITY_ID_1);
        stubRetryLookups(secondUserMessage, expiredUserMessageLog(secondUserMessage), ENTITY_ID_2);

        //WHEN
        retryService.enqueueMessage(ENTITY_ID_1);
        listAppender.list.clear();
        retryService.enqueueMessage(ENTITY_ID_2);

        //THEN
        List<ILoggingEvent> sendFailures = businessEvents(BUS_MESSAGE_SEND_FAILURE_CODE);
        assertFalse("the second expired message must produce at least one BUS-034 entry", sendFailures.isEmpty());
        sendFailures.forEach(event -> assertEquals(
                "each iteration of the retry worker must log its own message id, never the one left over from the previous iteration",
                MESSAGE_ID_2, mdcValue(event, MDC_MESSAGE_ID)));
        assertNull("the message id must not stay in the MDC of the worker thread after enqueueMessage returned",
                MDC.get(MDC_PROPERTY_PREFIX + MDC_MESSAGE_ID));
    }

    private RetryDefaultService newRetryDefaultService() {
        RetryDefaultService retryDefaultService = new RetryDefaultService();
        ReflectionTestUtils.setField(retryDefaultService, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(retryDefaultService, "userMessageService", userMessageService);
        ReflectionTestUtils.setField(retryDefaultService, "userMessageDao", userMessageDao);
        ReflectionTestUtils.setField(retryDefaultService, "userMessageLogDao", userMessageLogDao);
        ReflectionTestUtils.setField(retryDefaultService, "pModeProvider", pModeProvider);
        ReflectionTestUtils.setField(retryDefaultService, "updateRetryLoggingService", updateRetryLoggingService);
        return retryDefaultService;
    }

    @SuppressWarnings("unchecked")
    private <T> T withMdcCleanAspect(T target) {
        AspectJProxyFactory proxyFactory = new AspectJProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAspect(new MDCCleanAspect());
        return (T) proxyFactory.getProxy();
    }

    private void startCapturingBusinessErrors() {
        rootLogger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(ch.qos.logback.classic.Logger.ROOT_LOGGER_NAME);
        originalRootLevel = rootLogger.getLevel();
        rootLogger.setLevel(Level.ERROR);
        listAppender = new ListAppender<>();
        listAppender.setContext(rootLogger.getLoggerContext());
        listAppender.setName("retryExpiredMessageMdcTestAppender");
        listAppender.start();
        rootLogger.addAppender(listAppender);
    }

    /**
     * Stubs the lookups done by RetryDefaultService.doEnqueueMessage. The PMode lookup is delegated to the
     * aspect proxied LegacyPModeLookup so that the MDC keys are populated inside an @MDCKey method, exactly
     * like PModeProvider.findUserMessageExchangeContext does in production.
     */
    private void stubRetryLookups(UserMessage userMessage, UserMessageLog userMessageLog, long entityId) throws EbMS3Exception {
        when(userMessageDao.findByEntityId(entityId)).thenReturn(userMessage);
        when(userMessageLogDao.findByEntityIdSafely(entityId)).thenReturn(userMessageLog);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING))
                .thenAnswer(invocation -> legacyPModeLookup.findUserMessageExchangeContext(invocation.getArgument(0)));
        when(pModeProvider.getLegConfiguration(legacyPModeLookup.getPmodeKey()))
                .thenReturn(legacyPModeLookup.getLegConfiguration());
    }

    private List<ILoggingEvent> businessEvents(String businessCode) {
        return listAppender.list.stream()
                .filter(event -> businessCode.equals(mdcValue(event, MDC_BUSINESS_CODE)))
                .collect(Collectors.toList());
    }

    private String mdcValue(ILoggingEvent event, String key) {
        return event.getMDCPropertyMap().get(MDC_PROPERTY_PREFIX + key);
    }

    private UserMessage expiredUserMessage(String messageId, String conversationId, long entityId) {
        UserMessage userMessage = new UserMessage();
        userMessage.setEntityId(entityId);
        userMessage.setMessageId(messageId);
        userMessage.setConversationId(conversationId);
        userMessage.setTestMessage(false);
        userMessage.setSourceMessage(false);
        userMessage.setMessageFragment(false);
        userMessage.setMshRole(mshRole());
        userMessage.setPartyInfo(partyInfo());
        userMessage.setService(service());
        userMessage.setAction(action());
        return userMessage;
    }

    private UserMessageLog expiredUserMessageLog(UserMessage userMessage) {
        UserMessageLog userMessageLog = new UserMessageLog();
        userMessageLog.setEntityId(userMessage.getEntityId());
        userMessageLog.setUserMessage(userMessage);
        userMessageLog.setMessageStatus(messageStatus());
        userMessageLog.setNotificationStatus(notificationStatus());
        userMessageLog.setMshRole(mshRole());
        userMessageLog.setReceived(new Date(System.currentTimeMillis() - (RETRY_TIMEOUT_IN_MINUTES * 60000L * 10)));
        userMessageLog.setSendAttempts(1);
        userMessageLog.setSendAttemptsMax(3);
        userMessageLog.setScheduled(false);
        return userMessageLog;
    }

    private MessageExchangeConfiguration messageExchangeConfiguration() {
        return new MessageExchangeConfiguration("agreement", "domibus-blue", "domibus-red", "bdx:noprocess", "TC1Leg1", "pushTestcase1tc1Action");
    }

    private LegConfiguration legConfiguration() {
        ReceptionAwareness receptionAwareness = mock(ReceptionAwareness.class);
        when(receptionAwareness.getRetryTimeout()).thenReturn(RETRY_TIMEOUT_IN_MINUTES);
        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        when(legConfiguration.getReceptionAwareness()).thenReturn(receptionAwareness);
        return legConfiguration;
    }

    private MSHRoleEntity mshRole() {
        MSHRoleEntity mshRoleEntity = new MSHRoleEntity();
        mshRoleEntity.setRole(MSHRole.SENDING);
        return mshRoleEntity;
    }

    private MessageStatusEntity messageStatus() {
        MessageStatusEntity messageStatusEntity = new MessageStatusEntity();
        messageStatusEntity.setMessageStatus(MessageStatus.WAITING_FOR_RETRY);
        return messageStatusEntity;
    }

    private NotificationStatusEntity notificationStatus() {
        NotificationStatusEntity notificationStatusEntity = new NotificationStatusEntity();
        notificationStatusEntity.setStatus(NotificationStatus.NOT_REQUIRED);
        return notificationStatusEntity;
    }

    private PartyInfo partyInfo() {
        PartyId fromPartyId = new PartyId();
        fromPartyId.setValue("domibus-blue");
        From from = new From();
        from.setFromPartyId(fromPartyId);

        PartyId toPartyId = new PartyId();
        toPartyId.setValue("domibus-red");
        To to = new To();
        to.setToPartyId(toPartyId);

        PartyInfo partyInfo = new PartyInfo();
        partyInfo.setFrom(from);
        partyInfo.setTo(to);
        return partyInfo;
    }

    private ServiceEntity service() {
        ServiceEntity serviceEntity = new ServiceEntity();
        serviceEntity.setValue("bdx:noprocess");
        return serviceEntity;
    }

    private ActionEntity action() {
        ActionEntity actionEntity = new ActionEntity();
        actionEntity.setValue("TC1Leg1");
        return actionEntity;
    }

    /**
     * Reproduces the shape of PModeProvider.findUserMessageExchangeContext: the MDC keys are populated
     * inside a method annotated with {@link MDCKey}, so the aspect removes them again as soon as the
     * method returns.
     */
    public static class LegacyPModeLookup {

        private final MessageExchangeConfiguration messageExchangeConfiguration;

        private final LegConfiguration legConfiguration;

        public LegacyPModeLookup(MessageExchangeConfiguration messageExchangeConfiguration, LegConfiguration legConfiguration) {
            this.messageExchangeConfiguration = messageExchangeConfiguration;
            this.legConfiguration = legConfiguration;
        }

        @MDCKey({MDC_MESSAGE_ID, MDC_MESSAGE_ENTITY_ID, MDC_FROM, MDC_TO, MDC_SERVICE, MDC_ACTION})
        public MessageExchangeConfiguration findUserMessageExchangeContext(UserMessage userMessage) {
            UserMessageDefaultService.setMDCContext(userMessage);
            return messageExchangeConfiguration;
        }

        @MDCKey({MDC_MESSAGE_ID, MDC_MESSAGE_ENTITY_ID, MDC_FROM, MDC_TO, MDC_SERVICE, MDC_ACTION})
        public LegConfiguration findLegConfiguration(UserMessage userMessage) {
            UserMessageDefaultService.setMDCContext(userMessage);
            return legConfiguration;
        }

        public String getPmodeKey() {
            return messageExchangeConfiguration.getPmodeKey();
        }

        public LegConfiguration getLegConfiguration() {
            return legConfiguration;
        }
    }
}
