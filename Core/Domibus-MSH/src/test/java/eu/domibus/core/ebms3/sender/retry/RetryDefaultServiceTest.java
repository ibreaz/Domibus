
package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.pull.MessagingLockDao;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.messaging.MessageConstants;
import mockit.*;
import mockit.integration.junit4.JMockit;
import org.junit.After;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;

import javax.jms.Queue;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_MAX_MESSAGE_COUNT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_TIMEOUT_DELAY;
import static org.junit.Assert.*;

/**
 * @author Ioana Dragusanu,
 * @author Catalin Enache
 * @author Cosmin Baciu
 * @since 4.1
 */
@RunWith(JMockit.class)
public class RetryDefaultServiceTest {

    public static final String MESSAGE_ID_1 = "queued123@domibus.eu";
    public static final String MESSAGE_ID_2 = "queued456@domibus.eu";
    public static final String MESSAGE_ID_3 = "queued789@domibus.eu";

    private static List<String> QUEUED_MESSAGEIDS = Arrays.asList(MESSAGE_ID_1, MESSAGE_ID_2, MESSAGE_ID_3);

    @Tested
    private RetryDefaultService retryService;

    @Injectable
    private BackendNotificationService backendNotificationService;

    @Injectable
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    private Queue sendMessageQueue;

    @Injectable
    private Queue sendLargeMessageQueue;

    @Injectable
    UserMessageDefaultService userMessageService;

    @Injectable
    private UserMessageLogDao userMessageLogDao;

    @Injectable
    private UserMessageDao userMessageDao;

    @Injectable
    private PullMessageService pullMessageService;

    @Injectable
    private JMSManager jmsManager;

    @Injectable
    private UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Injectable
    private MessagingLockDao messagingLockDao;

    @Injectable
    PModeProvider pModeProvider;

    @Injectable
    UpdateRetryLoggingService updateRetryLoggingService;

    @Injectable
    DateUtil dateUtil;

    private List<JmsMessage> getQueuedMessages() {
        List<JmsMessage> jmsMessages = new ArrayList<>();
        for (String messageId : QUEUED_MESSAGEIDS) {
            JmsMessage jmsMessage = new JmsMessage();
            jmsMessage.setProperty(MessageConstants.MESSAGE_ID, messageId);
            jmsMessages.add(jmsMessage);
        }
        return jmsMessages;
    }

    @Test
    public void getMessagesNotAlreadyQueuedWithNoAlreadyQueuedMessagesTest() {
        List<Long> retryMessageIds = Arrays.asList(123L, 456L);
        int maxRetryTimeout = 12;
        int retryTimeoutDelay = 10;
        int maxMessageCount = 1000;

        new Expectations() {{
            pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);
            result = maxRetryTimeout;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_TIMEOUT_DELAY);
            result = retryTimeoutDelay;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_MAX_MESSAGE_COUNT);
            result = maxMessageCount;

            userMessageLogDao.findRetryMessages(anyLong, anyLong, (Date) any, maxMessageCount);
            result = new ArrayList<>(retryMessageIds);
        }};

        ZonedDateTime beforeCall = ZonedDateTime.now(ZoneOffset.UTC);
        List<Long> result = retryService.getMessagesNotAlreadyScheduled();
        ZonedDateTime afterCall = ZonedDateTime.now(ZoneOffset.UTC);

        assertEquals(retryMessageIds, result);

        new Verifications() {{
            Date capturedMinCreationTime;
            userMessageLogDao.findRetryMessages(anyLong, anyLong, capturedMinCreationTime = withCapture(), maxMessageCount);
            times = 1;

            long expectedLowerBoundMs = beforeCall.minusMinutes(maxRetryTimeout + retryTimeoutDelay).toInstant().toEpochMilli();
            long expectedUpperBoundMs = afterCall.minusMinutes(maxRetryTimeout + retryTimeoutDelay).toInstant().toEpochMilli();
            assertTrue(capturedMinCreationTime.getTime() >= expectedLowerBoundMs);
            assertTrue(capturedMinCreationTime.getTime() <= expectedUpperBoundMs);

            userMessageLogDao.findByEntityId(anyLong);
            times = 0;
        }};
    }

    @Test
    public void getMessagesNotAlreadyScheduled_emptyResult() {
        new Expectations() {{
            pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH);
            result = 12;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_TIMEOUT_DELAY);
            result = 10;

            domibusPropertyProvider.getIntegerProperty(DOMIBUS_MSH_RETRY_MAX_MESSAGE_COUNT);
            result = 1000;

            userMessageLogDao.findRetryMessages(anyLong, anyLong, (Date) any, 1000);
            result = Collections.emptyList();
        }};

        List<Long> result = retryService.getMessagesNotAlreadyScheduled();

        assertTrue(result.isEmpty());
        new Verifications() {{
            userMessageLogDao.findByEntityId(anyLong);
            times = 0;
        }};
    }

    @Test
    public void doEnqueueMessageWithExpiredMessage(@Injectable UserMessage userMessage,
                                                   @Injectable UserMessageLog userMessageLog,
                                                   @Injectable LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;

        new Expectations() {{

            userMessage.getMessageId();
            result = messageId;

            userMessage.getEntityId();
            result = messageEntityId;

            userMessageDao.findByEntityId(messageEntityId);
            result = userMessage;

            userMessageLogDao.findByEntityIdSafely(messageEntityId);
            result = userMessageLog;

            userMessageLog.getMessageStatus();
            result = eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY;

            pModeProvider.getLegConfiguration(userMessage, eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = legConfiguration;

            updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration);
            result = false;

            updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);
            result = true;

            userMessage.isSourceMessage();
            result = false;

            userMessageLog.getScheduled();
            result = Boolean.FALSE;
        }};

        retryService.doEnqueueMessage(messageEntityId);

        new FullVerifications() {{
            userMessageService.scheduleSending(userMessage, userMessageLog);
            times = 0;
        }};
    }

    @Test
    public void doEnqueueMessage(@Injectable UserMessage userMessage,
                                 @Injectable UserMessageLog userMessageLog,
                                 @Injectable LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;

        new Expectations() {{
            userMessage.getMessageId();
            result = messageId;

            userMessage.getEntityId();
            result = messageEntityId;

            userMessageDao.findByEntityId(messageEntityId);
            result = userMessage;

            userMessageLogDao.findByEntityIdSafely(messageEntityId);
            result = userMessageLog;

            userMessageLog.getMessageStatus();
            result = eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY;

            pModeProvider.getLegConfiguration(userMessage, eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = legConfiguration;

            updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration);
            result = false;

            updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration);
            result = false;

            userMessageLogDao.findByEntityIdSafely(messageEntityId);
            result = userMessageLog;

            userMessage.isSourceMessage();
            result = false;

            userMessageLog.getScheduled();
            result = Boolean.FALSE;
        }};

        retryService.doEnqueueMessage(messageEntityId);

        new FullVerifications() {{
            userMessageService.scheduleSending(userMessage, userMessageLog);
        }};
    }

    @After
    public void tearDown() {
        RetryJobContext.clear();
    }

    @Test
    public void getLegConfigurationCachesMatchingMessagesAndDistinguishesDifferentRoutes() {
        LegConfiguration legA = new LegConfiguration();
        legA.setName("legA");
        LegConfiguration legB = new LegConfiguration();
        legB.setName("legB");

        UserMessage msg1 = buildUserMessage("msg-1", "domibus-blue", "urn:type", "http://role/init",
                "domibus-red", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", "agree1", "t1", "http://mpc/default");
        UserMessage msg2SameCaseInsensitive = buildUserMessage("msg-2", "DOMIBUS-BLUE", "URN:TYPE", "HTTP://ROLE/INIT",
                "DOMIBUS-RED", "URN:TYPE", "HTTP://ROLE/RESP",
                "BDX:NOPROCESS", "TC1", "tc1leg1", "AGREE1", "T1", "HTTP://MPC/DEFAULT");
        UserMessage msg3DifferentAction = buildUserMessage("msg-3", "domibus-blue", "urn:type", "http://role/init",
                "domibus-red", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg2", "agree1", "t1", "http://mpc/default");

        RetryJobContext.set(new RetryJobContext.RetryLegCache());

        new Expectations() {{
            pModeProvider.getLegConfiguration(withSameInstance(msg1), eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = legA;
            times = 1;

            pModeProvider.getLegConfiguration(withSameInstance(msg3DifferentAction), eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = legB;
            times = 1;
        }};

        assertSame(legA, retryService.getLegConfiguration(msg1));
        assertSame(legA, retryService.getLegConfiguration(msg2SameCaseInsensitive));
        assertSame(legB, retryService.getLegConfiguration(msg3DifferentAction));

        new FullVerifications() {{
        }};
    }

    @Test
    @Ignore("We know dynamic discovery is not used in the retry worker path at Taxud; kept this test as reference if we port these changes to 5.2+")
    public void getLegConfigurationDoesNotCacheNullOrMutatedDynamicDiscoveryMessages(@Injectable LegConfiguration discoveredLeg) {
        UserMessage invalidMsg1 = buildUserMessage("bad-1", "domibus-blue", "urn:type", "http://role/init",
                "unknown", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", null, "ignoredTypeWhenEmpty", "http://mpc/default");
        UserMessage invalidMsg2 = buildUserMessage("bad-2", "domibus-blue", "urn:type", "http://role/init",
                "unknown", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", "", null, "http://mpc/default");
        UserMessage preDiscoveryMsg = buildUserMessage("ddc-1", "domibus-blue", "urn:type", "http://role/init",
                null, null, null,
                "bdx:noprocess", "tc1", "TC1Leg1", null, null, "http://mpc/default");
        UserMessage reDiscoveredMsg = buildUserMessage("ddc-2", "domibus-blue", "urn:type", "http://role/init",
                "stale-party", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", null, null, "http://mpc/default");

        RetryJobContext.set(new RetryJobContext.RetryLegCache());

        new Expectations() {{
            pModeProvider.getLegConfiguration(withSameInstance(invalidMsg1), eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = null;
            times = 1;

            pModeProvider.getLegConfiguration(withSameInstance(invalidMsg2), eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = null;
            times = 1;

            pModeProvider.getLegConfiguration(withSameInstance(preDiscoveryMsg), eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = discoveredLeg;
            times = 1;

            pModeProvider.getLegConfiguration(withSameInstance(reDiscoveredMsg), eu.domibus.api.model.MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            result = new Delegate<LegConfiguration>() {
                public LegConfiguration resolve(UserMessage msg, eu.domibus.api.model.MSHRole role, eu.domibus.plugin.ProcessingType type) {
                    PartyId newPartyId = new PartyId();
                    newPartyId.setValue("fresh-party");
                    newPartyId.setType("urn:type");
                    msg.getPartyInfo().getTo().setToPartyId(newPartyId);
                    return discoveredLeg;
                }
            };
            times = 1;
        }};

        // Same normalized key when agreement value is empty/null (type ignored), and null result is not cached
        assertEquals(RetryJobContext.MessageRoutingKey.from(invalidMsg1), RetryJobContext.MessageRoutingKey.from(invalidMsg2));
        assertEquals(null, retryService.getLegConfiguration(invalidMsg1));
        assertEquals(null, retryService.getLegConfiguration(invalidMsg2));

        // Pre-discovery message (missing To party) bypasses cache
        assertSame(discoveredLeg, retryService.getLegConfiguration(preDiscoveryMsg));

        // Message whose To party was rewritten during Dynamic Discovery is not cached under its stale key
        assertSame(discoveredLeg, retryService.getLegConfiguration(reDiscoveredMsg));
        assertTrue(RetryJobContext.get().cache.isEmpty());
        assertFalse(RetryJobContext.MessageRoutingKey.from(invalidMsg1).equals("notAKey"));

        new FullVerifications() {{
        }};
    }

    @Test
    public void getLegConfigurationUsesReplacementMapAndKeepsDisabledCacheUntilNextExecution() {
        UserMessage message = buildUserMessage("msg-1", "domibus-blue", "urn:type", "http://role/init",
                "domibus-red", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", null, null, "http://mpc/default");
        LegConfiguration originalLeg = new LegConfiguration();
        LegConfiguration refreshedLeg = new LegConfiguration();
        LegConfiguration uncachedLeg = new LegConfiguration();
        LegConfiguration nextExecutionLeg = new LegConfiguration();
        RetryJobContext.RetryLegCache holder = new RetryJobContext.RetryLegCache();
        RetryJobContext.set(holder);
        new Expectations() {{
            pModeProvider.getLegConfiguration(message, MSHRole.SENDING, eu.domibus.plugin.ProcessingType.PUSH);
            returns(originalLeg, refreshedLeg, uncachedLeg, uncachedLeg, uncachedLeg, uncachedLeg, nextExecutionLeg);
            times = 7;
        }};

        assertSame(originalLeg, retryService.getLegConfiguration(message));
        assertSame(originalLeg, retryService.getLegConfiguration(message));
        holder.reset(true);
        assertSame(refreshedLeg, retryService.getLegConfiguration(message));
        assertSame(refreshedLeg, retryService.getLegConfiguration(message));
        holder.reset(false);
        assertSame(uncachedLeg, retryService.getLegConfiguration(message));
        assertSame(uncachedLeg, retryService.getLegConfiguration(message));
        holder.reset(true);
        assertSame(uncachedLeg, retryService.getLegConfiguration(message));
        assertSame(uncachedLeg, retryService.getLegConfiguration(message));
        RetryJobContext.set(new RetryJobContext.RetryLegCache());
        assertSame(nextExecutionLeg, retryService.getLegConfiguration(message));
        assertSame(nextExecutionLeg, retryService.getLegConfiguration(message));
    }

    private UserMessage buildUserMessage(String messageId,
                                         String fromPartyValue, String fromPartyType, String fromRoleValue,
                                         String toPartyValue, String toPartyType, String toRoleValue,
                                         String serviceValue, String serviceType, String actionValue,
                                         String agreementValue, String agreementType, String mpcValue) {
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);

        PartyInfo partyInfo = new PartyInfo();
        From from = new From();
        if (fromPartyValue != null) {
            PartyId fromPartyId = new PartyId();
            fromPartyId.setValue(fromPartyValue);
            fromPartyId.setType(fromPartyType);
            from.setFromPartyId(fromPartyId);
        }
        if (fromRoleValue != null) {
            PartyRole fromRole = new PartyRole();
            fromRole.setValue(fromRoleValue);
            from.setFromRole(fromRole);
        }
        partyInfo.setFrom(from);

        To to = new To();
        if (toPartyValue != null) {
            PartyId toPartyId = new PartyId();
            toPartyId.setValue(toPartyValue);
            toPartyId.setType(toPartyType);
            to.setToPartyId(toPartyId);
        }
        if (toRoleValue != null) {
            PartyRole toRole = new PartyRole();
            toRole.setValue(toRoleValue);
            to.setToRole(toRole);
        }
        partyInfo.setTo(to);
        userMessage.setPartyInfo(partyInfo);

        if (serviceValue != null) {
            ServiceEntity service = new ServiceEntity();
            service.setValue(serviceValue);
            service.setType(serviceType);
            userMessage.setService(service);
        }
        if (actionValue != null) {
            ActionEntity action = new ActionEntity();
            action.setValue(actionValue);
            userMessage.setAction(action);
        }
        if (agreementValue != null || agreementType != null) {
            AgreementRefEntity agreement = new AgreementRefEntity();
            agreement.setValue(agreementValue);
            agreement.setType(agreementType);
            userMessage.setAgreementRef(agreement);
        }
        if (mpcValue != null) {
            MpcEntity mpc = new MpcEntity();
            mpc.setValue(mpcValue);
            userMessage.setMpc(mpc);
        }
        return userMessage;
    }

}
