package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.message.attempt.MessageAttemptService;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.pmode.provider.PModeProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SourceMessageSenderTest {

    @InjectMocks
    private SourceMessageSender sourceMessageSender;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private MSHDispatcher mshDispatcher;

    @Mock
    private EbMS3MessageBuilder messageBuilder;

    @Mock
    private ReliabilityChecker reliabilityChecker;

    @Mock
    private MessageAttemptService messageAttemptService;

    @Mock
    private MessageExchangeService messageExchangeService;

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected SplitAndJoinService splitAndJoinService;

    @Mock
    protected UserMessage userMessage;

    @Mock
    protected UserMessageLog userMessageLog;

    @Mock
    protected PartInfoService partInfoService;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Test
    public void sendMessage(@Mock Runnable task,
            @Mock Domain currentDomain) {

        when(domainContextProvider.getCurrentDomain()).thenReturn(currentDomain);

        sourceMessageSender.sendMessage(userMessage, userMessageLog);
        verify(domainContextProvider).getCurrentDomain();
        verify(domainTaskExecutor).submitLongRunningTask(any(), any(), isNull(), isNull());
    }

    @ParameterizedTest
    @EnumSource(value = ProcessingType.class, names = {"PUSH", "PULL"})
    public void doSendMessageUsesProcessingType(ProcessingType processingType,
            @Mock LegConfiguration legConfiguration,
            @Mock Party party,
            @Mock Security security,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws EbMS3Exception {
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "service", "action", "leg");
        String messageId = "test";
        String senderParty = "red_gw";
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(userMessageLog.getProcessingType()).thenReturn(processingType);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, processingType)).thenReturn(exchangeConfig);
        when(pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg())).thenReturn(legConfiguration);
        when(party.getName()).thenReturn(senderParty);
        when(pModeProvider.getPartyByName(exchangeConfig.getSenderParty())).thenReturn(party);
        when(pModeProvider.getPartyByName(exchangeConfig.getReceiverParty())).thenReturn(party);
        when(legConfiguration.getSecurity()).thenReturn(security);
        when(security.getSecurityProfile()).thenReturn("RSA");
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(anyString())).thenReturn(securityProfileConfiguration);

        sourceMessageSender.doSendMessage(userMessage, userMessageLog);
        verify(messageAttemptService).create(any());
        verify(pModeProvider).findUserMessageExchangeContext(userMessage, MSHRole.SENDING, processingType);
        verify(pModeProvider).getLegConfigurationByName(exchangeConfig.getLeg());
        verify(messageExchangeService).verifyReceiverCertificate(securityProfileConfiguration, legConfiguration, senderParty);
        verify(messageExchangeService).verifySenderCertificate(securityProfileConfiguration, legConfiguration, senderParty);
    }
}
