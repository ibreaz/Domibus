package eu.domibus.core.message.pull;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3UserMessage;
import eu.domibus.api.ebms3.model.mf.Ebms3MessageFragmentType;
import eu.domibus.api.ebms3.model.mf.Ebms3MessageHeaderType;
import eu.domibus.api.ebms3.model.mf.Ebms3TypeType;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartyInfo;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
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
import eu.domibus.core.ebms3.sender.Ebms3JaxbContextConfiguration;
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
import eu.domibus.core.util.xml.XMLUtilImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.MDC;

import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.soap.AttachmentPart;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.ws.WebServiceException;

import java.util.List;

import static eu.domibus.logging.DomibusLogger.MDC_PROPERTY_PREFIX;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Pull response handling with a mocked dispatcher is covered by the integration test
 * {@code eu.domibus.message.pull.PullRequestSenderIT} (Tomcat/Domibus-MSH-tomcat-common). These unit tests cover
 * fragment recognition and propagation, receipt scheduling, and the MDC-cleanup contract.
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
    private final SecurityProfile rsaProfile = new SecurityProfile(SecurityProfile.RSA, "RSA", 1);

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
        Party receiverParty = new Party();
        when(pModeProvider.getPartyByName("receiverParty")).thenReturn(receiverParty);
        when(securityProfileProvider.getSecurityProfileConfigurationForSending(legConfiguration, receiverParty))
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

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void processOutgoingPullRequestPropagatesFragmentMetadata(boolean fragment, @Mock Message map) throws Exception {
        SOAPMessage response = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        mockPullExchange(map, response);
        Ebms3Messaging messaging = createMessaging();
        UserMessage userMessage = mockUserMessageResponse(response, messaging);
        Ebms3MessageFragmentType fragmentType = fragment ? new Ebms3MessageFragmentType() : null;
        List<PartInfo> partInfos = List.of(new PartInfo());
        when(messageUtil.getMessageFragment(response)).thenReturn(fragmentType);
        when(userMessagePayloadService.handlePayloads(response, messaging, fragmentType)).thenAnswer(invocation -> {
            assertEquals(fragment, userMessage.isMessageFragment());
            return partInfos;
        });
        doAnswer(invocation -> {
            assertEquals(fragment, userMessage.isMessageFragment());
            return null;
        }).when(userMessageValidatorSpiService).validate(response, userMessage, partInfos);
        doAnswer(invocation -> {
            assertEquals(fragment, userMessage.isMessageFragment());
            return null;
        }).when(authorizationService).authorizeUserMessage(response, userMessage, rsaProfile);

        pullRequestSender.processOutgoingPullRequest(map);

        assertEquals(fragment, userMessage.isMessageFragment());
        verify(messageUtil).getMessageFragment(response);
        InOrder order = inOrder(soapEnvelopeValidator, userMessagePayloadService, pModeProvider,
                userMessageValidatorSpiService, authorizationService, userMessageHandlerService, userMessageDefaultService);
        order.verify(soapEnvelopeValidator).validateIfSoapBodyIsEmpty(response.getSOAPPart().getEnvelope(), "pulled-message");
        order.verify(userMessagePayloadService).handlePayloads(response, messaging, fragmentType);
        order.verify(pModeProvider).findUserMessageExchangeContext(userMessage, MSHRole.RECEIVING, ProcessingType.PULL, rsaProfile, null);
        order.verify(userMessageValidatorSpiService).validate(response, userMessage, partInfos);
        order.verify(authorizationService).authorizeUserMessage(response, userMessage, rsaProfile);
        order.verify(userMessageHandlerService).handleNewUserMessage(messageExchangeConfiguration, ProcessingType.PULL,
                response, userMessage, fragmentType, partInfos, SecurityProfile.RSA);
        order.verify(userMessageDefaultService).scheduleSendingPullReceipt("pulled-message", 17L, messageExchangeConfiguration.getPmodeKey());
    }

    @Test
    void processOutgoingPullRequestWithoutMessageDoesNotParseFragments(@Mock Message map) throws Exception {
        SOAPMessage response = mock(SOAPMessage.class);
        mockPullExchange(map, response);
        Ebms3Messaging messaging = new Ebms3Messaging();
        messaging.setSignalMessage(new Ebms3SignalMessage());
        when(messageUtil.getMessage(response)).thenReturn(messaging);

        pullRequestSender.processOutgoingPullRequest(map);

        verify(messageUtil, never()).getMessageFragment(any());
        verifyNoInteractions(userMessagePayloadService, userMessageValidatorSpiService,
                authorizationService, userMessageHandlerService, userMessageDefaultService);
        verify(pullFrequencyHelper).increaseError("pull-mpc");
        verify(pullRequestDao).deletePullRequest("pull-request-id");
    }

    @Test
    void processOutgoingPullRequestReadsFragmentAttachmentWithoutPayloadInfo(@Mock Message map) throws Exception {
        byte[] fragmentBytes = {1, 2, 3, 4};
        SOAPMessage response = createFragmentResponse();
        AttachmentPart attachment = response.createAttachmentPart();
        attachment.setRawContentBytes(fragmentBytes, 0, fragmentBytes.length, "application/octet-stream");
        attachment.setContentId("<fragment2>");
        response.addAttachmentPart(attachment);
        mockPullExchange(map, response);
        Ebms3Messaging messaging = createMessaging();
        UserMessage userMessage = mockUserMessageResponse(response, messaging);

        pullRequestSender.processOutgoingPullRequest(map);

        assertNull(messaging.getUserMessage().getPayloadInfo());
        assertTrue(userMessage.isMessageFragment());
        ArgumentCaptor<Ebms3MessageFragmentType> metadata = ArgumentCaptor.forClass(Ebms3MessageFragmentType.class);
        ArgumentCaptor<List<PartInfo>> parts = ArgumentCaptor.forClass(List.class);
        verify(userMessageHandlerService).handleNewUserMessage(eq(messageExchangeConfiguration), eq(ProcessingType.PULL),
                same(response), same(userMessage), metadata.capture(), parts.capture(), anyString());
        assertEquals("source-group", metadata.getValue().getGroupId());
        assertEquals(2L, metadata.getValue().getFragmentNum());
        assertEquals(3L, metadata.getValue().getFragmentCount());
        assertEquals(1, parts.getValue().size());
        PartInfo partInfo = parts.getValue().getFirst();
        assertEquals("cid:fragment2", partInfo.getHref());
        try (var input = partInfo.getPayloadDatahandler().getInputStream()) {
            assertArrayEquals(fragmentBytes, input.readAllBytes());
        }
        verify(messageUtil).getMessageFragment(response);
        verify(userMessageDefaultService).scheduleSendingPullReceipt("pulled-message", 17L, messageExchangeConfiguration.getPmodeKey());
    }

    @Test
    void processOutgoingPullRequestMissingFragmentAttachmentFailsWithoutReceipt(@Mock Message map) throws Exception {
        SOAPMessage response = createFragmentResponse();
        mockPullExchange(map, response);
        mockUserMessageResponse(response, createMessaging());

        WebServiceException exception = assertThrows(WebServiceException.class, () -> pullRequestSender.processOutgoingPullRequest(map));

        EbMS3Exception cause = assertInstanceOf(EbMS3Exception.class, exception.getCause());
        assertEquals(eu.domibus.common.ErrorCode.EbMS3ErrorCode.EBMS_0011, cause.getEbMS3ErrorCode());
        assertTrue(cause.getMessage().contains("cid:fragment2"));
        verifyNoInteractions(userMessageValidatorSpiService, authorizationService, userMessageHandlerService, userMessageDefaultService);
        verify(pullRequestDao).deletePullRequest("pull-request-id");
    }

    private void mockPullExchange(Message map, SOAPMessage response) throws Exception {
        when(map.getStringProperty(PullContext.PMODE_KEY)).thenReturn(messageExchangeConfiguration.getPmodeKey());
        when(map.getStringProperty(PullContext.PULL_REQUEST_ID)).thenReturn("pull-request-id");
        LegConfiguration leg = new LegConfiguration();
        Mpc mpc = new Mpc();
        mpc.setName("pull-mpc");
        leg.setDefaultMpc(mpc);
        Security security = new Security();
        security.setSecurityProfile(SecurityProfile.RSA);
        leg.setSecurity(security);
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(leg);
        Party receiverParty = new Party();
        when(pModeProvider.getPartyByName("receiverParty")).thenReturn(receiverParty);
        SecurityProfileConfiguration profile = mock(SecurityProfileConfiguration.class);
        when(profile.getSecurityProfile()).thenReturn(rsaProfile);
        when(securityProfileProvider.getSecurityProfileConfigurationForSending(leg, receiverParty)).thenReturn(profile);
        when(mshDispatcher.dispatch(any(), any(), eq(false), same(profile), same(leg), eq(messageExchangeConfiguration.getPmodeKey())))
                .thenReturn(response);
    }

    private Ebms3Messaging createMessaging() {
        Ebms3MessageInfo info = new Ebms3MessageInfo();
        info.setMessageId("pulled-message");
        Ebms3UserMessage userMessage = new Ebms3UserMessage();
        userMessage.setMessageInfo(info);
        Ebms3Messaging messaging = new Ebms3Messaging();
        messaging.setUserMessage(userMessage);
        return messaging;
    }

    private UserMessage mockUserMessageResponse(SOAPMessage response, Ebms3Messaging messaging) throws Exception {
        doReturn(messaging).when(messageUtil).getMessage(response);
        SecurityProfileMetadata metadata = new SecurityProfileMetadata();
        doReturn(new Ebms3MessagingWithSecurityProfileMetadata(messaging, metadata))
                .when(messageUtil).getMessagingWithSecurityProfileMetadata(response);
        when(securityProfileProvider.determineSecurityProfile(metadata)).thenReturn(rsaProfile);
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("pulled-message");
        userMessage.setEntityId(17L);
        userMessage.setPartyInfo(new PartyInfo());
        when(ebms3Converter.convertFromEbms3(messaging.getUserMessage())).thenReturn(userMessage);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.RECEIVING, ProcessingType.PULL, rsaProfile, null))
                .thenReturn(messageExchangeConfiguration);
        return userMessage;
    }

    private SOAPMessage createFragmentResponse() throws Exception {
        JAXBContext fragmentContext = new Ebms3JaxbContextConfiguration().jaxbContextMessageFragment();
        messageUtil = spy(new MessageUtil(null, fragmentContext, null, null, new XMLUtilImpl(null), null, null));
        pullRequestSender.messageUtil = messageUtil;
        pullRequestSender.userMessagePayloadService = new UserMessagePayloadServiceImpl(null, null, null, null, null);
        SOAPMessage response = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        Ebms3MessageFragmentType fragment = new Ebms3MessageFragmentType();
        fragment.setGroupId("source-group");
        fragment.setFragmentNum(2L);
        fragment.setFragmentCount(3L);
        fragment.setHref("cid:fragment2");
        Ebms3MessageHeaderType header = new Ebms3MessageHeaderType();
        header.setType(Ebms3TypeType.APPLICATION_XOP_XML);
        header.setContentType("multipart/related");
        header.setBoundary("source-boundary");
        header.setStart("source-start");
        fragment.setMessageHeader(header);
        fragmentContext.createMarshaller().marshal(new eu.domibus.api.ebms3.model.mf.ObjectFactory().createMessageFragment(fragment), response.getSOAPHeader());
        return response;
    }

}
