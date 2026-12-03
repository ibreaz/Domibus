
package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.pull.MessagingLockDao;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.*;

/**
 * @author Ioana Dragusanu,
 * @author Catalin Enache
 * @author Cosmin Baciu
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RetryDefaultServiceTest {

    public static final String MESSAGE_ID_1 = "queued123@domibus.eu";
    public static final String MESSAGE_ID_2 = "queued456@domibus.eu";
    public static final String MESSAGE_ID_3 = "queued789@domibus.eu";

    private static List<String> QUEUED_MESSAGEIDS = Arrays.asList(MESSAGE_ID_1, MESSAGE_ID_2, MESSAGE_ID_3);

    @InjectMocks
    private RetryDefaultService retryService;

    @Mock
    TsidUtil tsidUtil;

    @Mock
    DateUtil dateUtil;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    UserMessageDefaultService userMessageService;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private PullMessageService pullMessageService;

    @Mock
    private MessagingLockDao messagingLockDao;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    UpdateRetryLoggingService updateRetryLoggingService;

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
        List<Long> retryMessageIds = Arrays.asList(123L, 456L, 789L);
        when(pModeProvider.getMaxRetryTimeout(ProcessingType.PUSH)).thenReturn(12);
        when(userMessageLogDao.findRetryMessages(anyLong(), anyLong(), anyInt())).thenReturn(new ArrayList<>(retryMessageIds));

        List<Long> result = retryService.getMessagesNotAlreadyScheduled();
        assertEquals(3, result.size());

        assertEquals(result, retryMessageIds);
    }

    @Test
    public void doEnqueueMessageWithExpiredMessage(@Mock UserMessageLog userMessageLog,
            @Mock ProcessingType processingType,
            @Mock LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;


        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setSourceMessage(false);
        when(userMessageLogDao.findByEntityIdWithUserMessage(messageEntityId)).thenReturn(userMessageLog);
        when(userMessageLog.getUserMessage()).thenReturn(userMessage);
        when(userMessageLog.getMessageStatus()).thenReturn(eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY);
        when(updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration)).thenReturn(false);
        when(updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration)).thenReturn(true);
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("agreement", "blue_gw", "red_gw", "service", "action", "leg1", "mpc");
        when(userMessageLog.getProcessingType()).thenReturn(processingType);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, processingType)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName("leg1")).thenReturn(legConfiguration);
        when(userMessageLog.getScheduled()).thenReturn(null);

        retryService.doEnqueueMessage(messageEntityId);
        verify(userMessageService, never()).scheduleSending(userMessage, userMessageLog);
    }

    @Test
    public void doEnqueueMessage(@Mock UserMessageLog userMessageLog,
            @Mock LegConfiguration legConfiguration) throws EbMS3Exception {
        String messageId = "123";
        long messageEntityId = 123L;

        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(messageId);
        userMessage.setSourceMessage(false);
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("agreement", "blue_gw", "red_gw", "service", "action", "leg1", "mpc");
        when(userMessageLogDao.findByEntityIdWithUserMessage(messageEntityId)).thenReturn(userMessageLog);
        when(userMessageLog.getUserMessage()).thenReturn(userMessage);
        when(userMessageLog.getMessageStatus()).thenReturn(eu.domibus.api.model.MessageStatus.WAITING_FOR_RETRY);
        when(updateRetryLoggingService.failIfInvalidConfig(userMessage, userMessageLog, legConfiguration)).thenReturn(false);
        when(updateRetryLoggingService.failIfExpired(userMessage, userMessageLog, legConfiguration)).thenReturn(false);
        when(userMessageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName("leg1")).thenReturn(legConfiguration);
        when(userMessageLog.getScheduled()).thenReturn(null);

        retryService.doEnqueueMessage(messageEntityId);
        verify(userMessageService).scheduleSending(userMessage, userMessageLog);
    }

    @AfterEach
    public void tearDown() {
        RetryJobContext.clear();
    }

    @Test
    public void getLegConfigurationCachesMatchingStaticReceiverMessagesAndDistinguishesDifferentRoutes(@Mock UserMessageLog userMessageLog) throws EbMS3Exception {
        LegConfiguration legA = new LegConfiguration();
        legA.setName("legA");
        LegConfiguration legB = new LegConfiguration();
        legB.setName("legB");
        Party staticReceiver = buildParty("red_gw", false);
        MessageExchangeConfiguration exchangeA = new MessageExchangeConfiguration("agree1", "blue_gw", "red_gw", "service", "TC1Leg1", "legA", "mpc");
        MessageExchangeConfiguration exchangeB = new MessageExchangeConfiguration("agree1", "blue_gw", "red_gw", "service", "TC1Leg2", "legB", "mpc");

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

        when(userMessageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        when(pModeProvider.findUserMessageExchangeContext(same(msg1), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(exchangeA);
        when(pModeProvider.findUserMessageExchangeContext(same(msg3DifferentAction), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(exchangeB);
        when(pModeProvider.getLegConfigurationByName("legA")).thenReturn(legA);
        when(pModeProvider.getLegConfigurationByName("legB")).thenReturn(legB);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(staticReceiver);

        assertSame(legA, retryService.getLegConfiguration(msg1, userMessageLog));
        assertSame(legA, retryService.getLegConfiguration(msg2SameCaseInsensitive, userMessageLog));
        assertSame(legB, retryService.getLegConfiguration(msg3DifferentAction, userMessageLog));

        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(msg1), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(msg3DifferentAction), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).getLegConfigurationByName("legA");
        verify(pModeProvider, times(1)).getLegConfigurationByName("legB");
        verify(pModeProvider, times(2)).getPartyByName("red_gw");
        verifyNoMoreInteractions(pModeProvider);
    }

    @Test
    public void getLegConfigurationDoesNotCacheNullDynamicReceiverOrMutatedMessages(@Mock UserMessageLog userMessageLog,
                                                                                   @Mock LegConfiguration discoveredLeg,
                                                                                   @Mock LegConfiguration dynamicLeg,
                                                                                   @Mock LegConfiguration vanishedPartyLeg) throws EbMS3Exception {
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
        UserMessage dynamicReceiverMsg1 = buildUserMessage("dyn-1", "domibus-blue", "urn:type", "http://role/init",
                "dynamic-party", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", null, null, "http://mpc/default");
        UserMessage dynamicReceiverMsg2 = buildUserMessage("dyn-2", "domibus-blue", "urn:type", "http://role/init",
                "dynamic-party", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", null, null, "http://mpc/default");
        UserMessage vanishedPartyMsg = buildUserMessage("vanished-1", "domibus-blue", "urn:type", "http://role/init",
                "vanished-party", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", null, null, "http://mpc/default");

        MessageExchangeConfiguration discoveredExchange = new MessageExchangeConfiguration(null, "blue_gw", "fresh_gw", "service", "TC1Leg1", "discoveredLeg", "mpc");
        MessageExchangeConfiguration dynamicExchange = new MessageExchangeConfiguration(null, "blue_gw", "dynamic_gw", "service", "TC1Leg1", "dynamicLeg", "mpc");
        MessageExchangeConfiguration vanishedExchange = new MessageExchangeConfiguration(null, "blue_gw", "vanished_gw", "service", "TC1Leg1", "vanishedLeg", "mpc");

        RetryJobContext.set(new RetryJobContext.RetryLegCache());

        when(userMessageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        when(pModeProvider.findUserMessageExchangeContext(same(invalidMsg1), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(null);
        when(pModeProvider.findUserMessageExchangeContext(same(invalidMsg2), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(null);
        when(pModeProvider.findUserMessageExchangeContext(same(preDiscoveryMsg), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(discoveredExchange);
        when(pModeProvider.findUserMessageExchangeContext(same(reDiscoveredMsg), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenAnswer(invocation -> {
            UserMessage msg = invocation.getArgument(0);
            PartyId newPartyId = new PartyId();
            newPartyId.setValue("fresh-party");
            newPartyId.setType("urn:type");
            msg.getPartyInfo().getTo().setToPartyId(newPartyId);
            return discoveredExchange;
        });
        when(pModeProvider.findUserMessageExchangeContext(same(dynamicReceiverMsg1), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(dynamicExchange);
        when(pModeProvider.findUserMessageExchangeContext(same(dynamicReceiverMsg2), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(dynamicExchange);
        when(pModeProvider.findUserMessageExchangeContext(same(vanishedPartyMsg), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(vanishedExchange);
        when(pModeProvider.getLegConfigurationByName("discoveredLeg")).thenReturn(discoveredLeg);
        when(pModeProvider.getLegConfigurationByName("dynamicLeg")).thenReturn(dynamicLeg);
        when(pModeProvider.getLegConfigurationByName("vanishedLeg")).thenReturn(vanishedPartyLeg);
        when(pModeProvider.getPartyByName("dynamic_gw")).thenReturn(buildParty("dynamic_gw", true));
        when(pModeProvider.getPartyByName("vanished_gw")).thenReturn(null);

        // Same normalized key when agreement value is empty/null (type ignored), and null result is not cached
        assertEquals(RetryJobContext.MessageRoutingKey.from(invalidMsg1), RetryJobContext.MessageRoutingKey.from(invalidMsg2));
        assertNull(retryService.getLegConfiguration(invalidMsg1, userMessageLog));
        assertNull(retryService.getLegConfiguration(invalidMsg2, userMessageLog));

        // Pre-discovery message (missing To party) bypasses cache
        assertSame(discoveredLeg, retryService.getLegConfiguration(preDiscoveryMsg, userMessageLog));

        // Message whose To party was rewritten during Dynamic Discovery is not cached under its stale key
        assertSame(discoveredLeg, retryService.getLegConfiguration(reDiscoveredMsg, userMessageLog));

        // Dynamic receiver party is not cached, so subsequent messages with the same routing key still resolve through PModeProvider
        assertSame(dynamicLeg, retryService.getLegConfiguration(dynamicReceiverMsg1, userMessageLog));
        assertSame(dynamicLeg, retryService.getLegConfiguration(dynamicReceiverMsg2, userMessageLog));

        // Receiver party missing from PMode at cache-eligibility check is not cached
        assertSame(vanishedPartyLeg, retryService.getLegConfiguration(vanishedPartyMsg, userMessageLog));

        assertTrue(RetryJobContext.get().cache.isEmpty());
        assertFalse(RetryJobContext.MessageRoutingKey.from(invalidMsg1).equals("notAKey"));

        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(invalidMsg1), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(invalidMsg2), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(preDiscoveryMsg), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(reDiscoveredMsg), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(dynamicReceiverMsg1), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(dynamicReceiverMsg2), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(1)).findUserMessageExchangeContext(same(vanishedPartyMsg), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(pModeProvider, times(2)).getLegConfigurationByName("discoveredLeg");
        verify(pModeProvider, times(2)).getLegConfigurationByName("dynamicLeg");
        verify(pModeProvider, times(1)).getLegConfigurationByName("vanishedLeg");
        verify(pModeProvider, times(2)).getPartyByName("dynamic_gw");
        verify(pModeProvider, times(1)).getPartyByName("vanished_gw");
        verifyNoMoreInteractions(pModeProvider);
    }

    @Test
    public void getLegConfigurationUsesReplacementMapAndKeepsDisabledCacheUntilNextExecution(@Mock UserMessageLog userMessageLog) throws EbMS3Exception {
        UserMessage message = buildUserMessage("msg-1", "domibus-blue", "urn:type", "http://role/init",
                "domibus-red", "urn:type", "http://role/resp",
                "bdx:noprocess", "tc1", "TC1Leg1", null, null, "http://mpc/default");
        LegConfiguration originalLeg = new LegConfiguration();
        LegConfiguration refreshedLeg = new LegConfiguration();
        LegConfiguration uncachedLeg = new LegConfiguration();
        LegConfiguration nextExecutionLeg = new LegConfiguration();
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration(null, "blue_gw", "red_gw", "service", "TC1Leg1", "leg1", "mpc");
        Party staticReceiver = buildParty("red_gw", false);
        RetryJobContext.RetryLegCache holder = new RetryJobContext.RetryLegCache();
        RetryJobContext.set(holder);

        when(userMessageLog.getProcessingType()).thenReturn(ProcessingType.PUSH);
        when(pModeProvider.findUserMessageExchangeContext(message, MSHRole.SENDING, ProcessingType.PUSH)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName("leg1"))
                .thenReturn(originalLeg, refreshedLeg, uncachedLeg, uncachedLeg, uncachedLeg, uncachedLeg, nextExecutionLeg);
        when(pModeProvider.getPartyByName("red_gw")).thenReturn(staticReceiver);

        assertSame(originalLeg, retryService.getLegConfiguration(message, userMessageLog));
        assertSame(originalLeg, retryService.getLegConfiguration(message, userMessageLog));
        holder.reset(true);
        assertSame(refreshedLeg, retryService.getLegConfiguration(message, userMessageLog));
        assertSame(refreshedLeg, retryService.getLegConfiguration(message, userMessageLog));
        holder.reset(false);
        assertSame(uncachedLeg, retryService.getLegConfiguration(message, userMessageLog));
        assertSame(uncachedLeg, retryService.getLegConfiguration(message, userMessageLog));
        holder.reset(true);
        assertSame(uncachedLeg, retryService.getLegConfiguration(message, userMessageLog));
        assertSame(uncachedLeg, retryService.getLegConfiguration(message, userMessageLog));
        RetryJobContext.set(new RetryJobContext.RetryLegCache());
        assertSame(nextExecutionLeg, retryService.getLegConfiguration(message, userMessageLog));
        assertSame(nextExecutionLeg, retryService.getLegConfiguration(message, userMessageLog));

        verify(pModeProvider, times(7)).findUserMessageExchangeContext(message, MSHRole.SENDING, ProcessingType.PUSH);
        verify(pModeProvider, times(7)).getLegConfigurationByName("leg1");
        verify(pModeProvider, times(3)).getPartyByName("red_gw");
        verifyNoMoreInteractions(pModeProvider);
    }

    private Party buildParty(String name, boolean dynamic) {
        Party party = new Party();
        party.setName(name);
        party.setDynamic(dynamic);
        return party;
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
