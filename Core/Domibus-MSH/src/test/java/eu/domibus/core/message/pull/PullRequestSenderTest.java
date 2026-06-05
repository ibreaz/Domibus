package eu.domibus.core.message.pull;

import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Mpc;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.generator.id.MessageIdGenerator;
import eu.domibus.core.message.*;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pulling.PullRequestDao;
import eu.domibus.core.status.DomibusStatusService;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.MDC;

import jakarta.jms.JMSException;
import jakarta.jms.Message;

import static eu.domibus.logging.DomibusLogger.MDC_PROPERTY_PREFIX;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16821")
class PullRequestSenderTest {
    @InjectMocks
    private PullRequestSender pullRequestSender;
    
    @Mock
    protected MessageUtil messageUtil;

    @Mock
    SoapEnvelopeValidator soapEnvelopeValidator;

    @Mock
    private MSHDispatcher mshDispatcher;

    @Mock
    private EbMS3MessageBuilder messageBuilder;

    @Mock
    private UserMessageHandlerService userMessageHandlerService;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Mock
    protected TestMessageValidator testMessageValidator;

    @Mock
    private UserMessageErrorCreator userMessageErrorCreator;

    @Mock
    private BackendNotificationService backendNotificationService;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private PolicyService policyService;

    @Mock
    private DomibusStatusService domibusStatusService;

    @Mock
    private UserMessageDefaultService userMessageDefaultService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    protected Ebms3Converter ebms3Converter;

    @Mock
    private PullFrequencyHelper pullFrequencyHelper;

    @Mock
    private PullRequestDao pullRequestDao;

    @Mock
    protected UserMessagePayloadService userMessagePayloadService;

    @Mock
    MessageIdGenerator messageIdGenerator;

    MessageExchangeConfiguration messageExchangeConfiguration = new MessageExchangeConfiguration("agreementName", "senderParty", "receiverParty", "service", "action", "leg");

    @Test
    void processPullRequestClearCustomKeys(@Mock Message map) throws JMSException {
        String domibusKey = MDC_PROPERTY_PREFIX + "some_key";
        String otherKey = "some_key";
        MDC.put(domibusKey, "val1");
        MDC.put(otherKey, "val2");
        when(domibusStatusService.isNotReady()).thenReturn(false);
        when(map.getStringProperty(PullContext.PMODE_KEY)).thenReturn(messageExchangeConfiguration.getPmodeKey());

        pullRequestSender.processPullRequest(map);

        assertNull(MDC.get(domibusKey));
        assertNotNull(MDC.get(otherKey));
    }

    @Test
    void test(@Mock Message map) throws JMSException, EbMS3Exception {
        String domainCode = "domainCode";
        String mpcQualifiedName = "mpcQualifiedName";
        String pullRequestId = "pullRequestId";
        final Security security = new Security();
        security.setSecurityProfile(SecurityProfile.RSA);
        String notifyBusinessOnError = "false";
        LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setDefaultMpc(new Mpc());
        legConfiguration.getDefaultMpc().setName(mpcQualifiedName);
        legConfiguration.setSecurity(security);

        Party receiverParty = new Party();

        when(map.getStringProperty(MessageConstants.DOMAIN)).thenReturn(domainCode);

        when(map.getStringProperty(PullContext.MPC)).thenReturn(mpcQualifiedName);

        when(map.getStringProperty(PullContext.PMODE_KEY)).thenReturn(messageExchangeConfiguration.getPmodeKey());

        when(map.getStringProperty(PullContext.PULL_REQUEST_ID)).thenReturn(pullRequestId);

        when(map.getStringProperty(PullContext.NOTIFY_BUSINNES_ON_ERROR)).thenReturn(notifyBusinessOnError);

        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);

        when(pModeProvider.getPartyByName("receiverParty")).thenReturn(receiverParty);

        pullRequestSender.processPullRequest(map);
        Ebms3SignalMessage signalMessage;
        verify(messageBuilder).buildSOAPMessage(signalMessage = any(), null);
        assertEquals(mpcQualifiedName, signalMessage.getPullRequest().getMpc());
        verify(pullFrequencyHelper).success(mpcQualifiedName);
        verify(domainContextProvider).setCurrentDomainWithValidation(domainCode);
    }

}
