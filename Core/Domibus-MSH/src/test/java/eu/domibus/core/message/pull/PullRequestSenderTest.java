package eu.domibus.core.message.pull;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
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
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pulling.PullRequestDao;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.core.status.DomibusStatusService;
import eu.domibus.core.util.MessageUtil;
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
import jakarta.xml.soap.SOAPMessage;

import static eu.domibus.logging.DomibusLogger.MDC_PROPERTY_PREFIX;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The end-to-end pull exchange (dispatch, response handling, receipt building) is covered by the integration test
 * {@code eu.domibus.message.pull.PullRequestSenderIT} (Tomcat/Domibus-MSH-tomcat-common). This unit test only keeps
 * the MDC-cleanup contract, which the IT does not assert.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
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

    @Mock
    private AuthorizationServiceImpl authorizationService;

    @Mock
    private UserMessageValidatorSpiService userMessageValidatorSpiService;

    MessageExchangeConfiguration messageExchangeConfiguration = new MessageExchangeConfiguration("agreementName", "senderParty", "receiverParty", "service", "action", "leg");

    @Test
    void processOutgoingPullRequestClearCustomKeys(@Mock Message map) throws JMSException, jakarta.xml.soap.SOAPException, EbMS3Exception {
        String domibusKey = MDC_PROPERTY_PREFIX + "some_key";
        String otherKey = "some_key";
        MDC.put(domibusKey, "val1");
        MDC.put(otherKey, "val2");
        when(domibusStatusService.isNotReady()).thenReturn(false);
        when(map.getStringProperty(PullContext.PMODE_KEY)).thenReturn(messageExchangeConfiguration.getPmodeKey());

        LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setDefaultMpc(new Mpc());
        Security security = new Security();
        security.setSecurityProfile(SecurityProfile.RSA);
        legConfiguration.setSecurity(security);
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        when(pModeProvider.getPartyByName("receiverParty")).thenReturn(new Party());
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(SecurityProfile.RSA))
                .thenReturn(mock(SecurityProfileConfiguration.class));

        SOAPMessage response = mock(SOAPMessage.class);
        when(mshDispatcher.dispatch(any(), any(), eq(false), any(), any(), any())).thenReturn(response);

        Ebms3Messaging ebms3Messaging = mock(Ebms3Messaging.class);
        Ebms3SignalMessage ebms3SignalMessage = mock(Ebms3SignalMessage.class);
        when(ebms3SignalMessage.getError()).thenReturn(java.util.Collections.emptySet());
        when(ebms3Messaging.getSignalMessage()).thenReturn(ebms3SignalMessage);
        when(messageUtil.getMessage(response)).thenReturn(ebms3Messaging);

        pullRequestSender.processOutgoingPullRequest(map);

        assertNull(MDC.get(domibusKey));
        assertNotNull(MDC.get(otherKey));
    }

}
