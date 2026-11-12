package eu.domibus.core.message;

import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.Timer;
import eu.domibus.api.ebms3.model.Ebms3PartInfo;
import eu.domibus.api.ebms3.model.Ebms3PartProperties;
import eu.domibus.api.ebms3.model.Ebms3Property;
import eu.domibus.api.ebms3.model.mf.Ebms3MessageFragmentType;
import eu.domibus.api.ebms3.model.mf.Ebms3MessageHeaderType;
import eu.domibus.api.model.*;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.routing.BackendFilter;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.jms.recovery.JmsRecoveryService;
import eu.domibus.core.message.compression.CompressionException;
import eu.domibus.core.message.compression.CompressionService;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.receipt.AS4ReceiptService;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.message.splitandjoin.MessageGroupService;
import eu.domibus.core.payload.PayloadProfileValidator;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.InvalidPayloadSizeException;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.plugin.routing.RoutingService;
import eu.domibus.core.plugin.validation.SubmissionValidatorService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.validation.validators.MessagePropertyValidator;
import eu.domibus.core.pmode.validation.validators.PropertyProfileValidator;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Spy;

import jakarta.xml.soap.SOAPMessage;
import java.math.BigInteger;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * The full happy-path reception flow ({@code handleNewUserMessage} through receipt generation) is covered
 * end-to-end by {@code eu.domibus.core.message.MshWebServiceTestIT} (Tomcat/Domibus-MSH-tomcat-common), which
 * invokes the real MSH endpoint with real SOAP messages. This unit test keeps the branch and error-path
 * coverage (fragment validation, payload/compression failures, duplicate detection) that the IT does not reach.
 *
 * @author Thomas Dussart
 * @author Catalin Enache
 * @since 3.3
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "ConstantConditions"})
@ExtendWith(MockitoExtension.class)
public class UserMessageHandlerServiceImplTest {

    @Mock
    SubmissionValidatorService submissionValidatorService;
    @Mock
    DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;
    @Mock
    SoapUtil soapUtil;
    @Mock
    BackendNotificationService backendNotificationService;
    @Mock
    RoutingService routingService;
    @Mock
    NonRepudiationService nonRepudiationService;
    @Mock
    MessagingService messagingService;
    @Mock
    UserMessageLogDao userMessageLogDao;
    @Mock
    PModeProvider pModeProvider;
    @Mock
    CompressionService compressionService;
    @Mock
    PayloadProfileValidator payloadProfileValidator;
    @Mock
    PropertyProfileValidator propertyProfileValidator;
    @Mock
    SOAPMessage soapRequestMessage;
    @Mock
    MessageGroupDao messageGroupDao;
    @Mock
    UserMessageDefaultService userMessageService;
    @Mock
    AS4ReceiptService as4ReceiptService;
    @Mock
    MessageGroupService messageGroupService;
    @Mock
    MessagePropertyValidator messagePropertyValidator;
    @Mock
    PartInfoServiceImpl partInfoService;
    @Mock
    MshRoleDao mshRoleDao;
    @Mock
    MessageFragmentDao messageFragmentDao;
    @Mock
    UserMessagePersistenceService userMessagePersistenceService;

    @Mock
    JmsRecoveryService jmsRecoveryService;

    @Mock
    UserMessageContextKeyProvider userMessageContextKeyProvider;
    @Mock
    LegConfiguration legConfiguration;
    @Mock
    UserMessage userMessage;
    @Mock
    BackendFilter matchingBackendFilter;
    @Mock
    SOAPMessage request;
    @Mock
    UserMessageLog userMessageLog;
    @Mock
    Ebms3MessageFragmentType ebms3MessageFragmentType;
    @Mock
    Ebms3MessageHeaderType ebms3MessageHeaderType;
    @Mock
    MessageGroupEntity messageGroupEntity;
    @Mock
    TestMessageValidator testMessageValidator;
    @Mock
    Party to;
    @Mock
    MetricRegistry metricRegistry;

    @Spy
    @InjectMocks
    UserMessageHandlerServiceImpl userMessageHandlerService;

    final MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("OAE", "blue_gw", "red_gw", "testService1", "tc1Action", "pushTestcase1tc1Action");
    private static final String LEG = "pushTestcase1tc1Action";
    private static final String STRING_TYPE = "string";
    private static final String DEF_PARTY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    private static final String RED = "red_gw";
    private static final String BLUE = "blue_gw";
    private static final String FINAL_RECEIPIENT_VALUE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4";


    @BeforeEach
    public void setUp() {
        Mockito.lenient().when(metricRegistry.timer(Mockito.anyString())).thenReturn(new Timer());
        Mockito.lenient().doAnswer(invocation -> {
            invocation.<Runnable>getArgument(1).run();
            return null;
        }).when(jmsRecoveryService).executeWithJmsRecovery(Mockito.any(), Mockito.any(), Mockito.any());
    }

    protected MessageProperty createMessageProperty(String name, String value) {
        MessageProperty aProperty = new MessageProperty();
        aProperty.setValue(value);
        aProperty.setName(name);
        aProperty.setType(UserMessageHandlerServiceImplTest.STRING_TYPE);
        return aProperty;
    }


    @ParameterizedTest
    @EnumSource(value = ProcessingType.class, names = {"PUSH", "PULL"})
    public void handleIncomingFragmentPreservesProcessingTypeAndDefersProfiles(ProcessingType processingType) throws Exception {
        Mockito.when(routingService.getMatchingBackendFilter(userMessage)).thenReturn(matchingBackendFilter);
        Mockito.when(matchingBackendFilter.getBackendName()).thenReturn("backEndName");
        Mockito.when(userMessage.getMessageId()).thenReturn("1234");
        Mockito.doNothing().when(partInfoService).checkPartInfoCharset(userMessage, null);
        Mockito.when(pModeProvider.getPartyByName(exchangeConfig.getReceiverParty())).thenReturn(to);
        Ebms3MessageFragmentType fragment = new Ebms3MessageFragmentType();
        fragment.setMessageHeader(new Ebms3MessageHeaderType());
        fragment.setGroupId("source-message-group");
        fragment.setFragmentNum(2L);
        Mockito.when(legConfiguration.getSplitting()).thenReturn(Mockito.mock(Splitting.class));
        stubPayloadsNotStoredInDatabase();

        userMessageHandlerService.handleIncomingMessage(legConfiguration, exchangeConfig, processingType, soapRequestMessage, userMessage, fragment, null, false, null, null);

        Mockito.verify(soapUtil, Mockito.times(1)).logMessage(soapRequestMessage);
        Mockito.verify(messagePropertyValidator, Mockito.times(1)).validate(userMessage, MSHRole.RECEIVING);
        Mockito.verifyNoInteractions(payloadProfileValidator, propertyProfileValidator);
        Mockito.verify(userMessagePersistenceService).saveIncomingMessage(Mockito.eq(legConfiguration), Mockito.eq(userMessage),
                Mockito.eq(processingType), Mockito.isNull(), Mockito.eq(NotificationStatus.NOT_REQUIRED),
                Mockito.eq("backEndName"), Mockito.isNull(), Mockito.isNull(), Mockito.any(), Mockito.any());
        Mockito.verify(messageFragmentDao).create(Mockito.argThat(record -> record.getUserMessage() == userMessage
                && record.getFragmentNumber() == 2L && "source-message-group".equals(record.getGroup().getGroupId())));
        Mockito.verify(messageGroupService, Mockito.times(1)).incrementReceivedFragments("source-message-group", "backEndName");
    }

    public static Ebms3PartInfo getPartInfo(String name, String value, String href) {
        Ebms3PartInfo partInfo = new Ebms3PartInfo();
        Ebms3PartProperties partProperties = new Ebms3PartProperties();
        partProperties.setProperty(new HashSet<>());
        partProperties.getProperty().add(createProperty(name, value));
        partInfo.setPartProperties(partProperties);
        partInfo.setHref(href);
        return partInfo;
    }

    protected static Ebms3Property createProperty(String name, String value) {
        Ebms3Property aProperty = new Ebms3Property();
        aProperty.setValue(value);
        aProperty.setName(name);
        aProperty.setType(STRING_TYPE);
        return aProperty;
    }


    @Test
    public void testPersistReceivedMessage_ValidationException() throws EbMS3Exception {
        Mockito.when(userMessage.getMessageId()).thenReturn("messageId");
        Mockito.doNothing().when(compressionService).handleDecompression(userMessage, null, legConfiguration);
        EbMS3Exception validationException = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                .message("Property missing exception")
                .refToMessageId("Message Id")
                .build();
        Mockito.doThrow(validationException).when(propertyProfileValidator).validate(userMessage, legConfiguration);
        try {
            userMessageHandlerService.persistReceivedMessage(soapRequestMessage, legConfiguration, exchangeConfig, ProcessingType.PUSH, userMessage, null, null, "", null, () -> {}, null);
            fail();
        } catch (Exception e) {
            Assertions.assertInstanceOf(EbMS3Exception.class, e, "Expecting Ebms3 exception");
            Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, ((EbMS3Exception) e).getEbMS3ErrorCode());
        }
        Mockito.verify(payloadProfileValidator).validate(userMessage, null, legConfiguration);
        Mockito.verify(propertyProfileValidator).validate(userMessage, legConfiguration);
    }

    @Test
    public void testPersistReceivedMessage_CompressionError() throws EbMS3Exception {
        Mockito.doNothing().when(compressionService).handleDecompression(userMessage, null, legConfiguration);
        Mockito.doThrow(new CompressionException("Could not store binary data for message ", null))
                .when(messagingService).storeMessagePayloads(Mockito.eq(userMessage), Mockito.isNull(), Mockito.eq(MSHRole.RECEIVING), Mockito.eq(legConfiguration), Mockito.anyString());
        Mockito.when(userMessage.getMessageId()).thenReturn("TestMessageId123");

        try {
            userMessageHandlerService.persistReceivedMessage(soapRequestMessage, legConfiguration, exchangeConfig, ProcessingType.PUSH, userMessage, null, null, "", null, () -> {}, null);
            fail("Exception for compression failure expected!");
        } catch (EbMS3Exception e) {
            Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0303, e.getEbMS3ErrorCode());
        }
        Mockito.verify(payloadProfileValidator).validate(userMessage, null, legConfiguration);
        Mockito.verify(propertyProfileValidator).validate(userMessage, legConfiguration);
        Mockito.verify(messagingService).storeMessagePayloads(Mockito.eq(userMessage), Mockito.isNull(), Mockito.eq(MSHRole.RECEIVING), Mockito.eq(legConfiguration), Mockito.anyString());
        Mockito.verify(userMessageLogDao, Mockito.never()).create(Mockito.any(UserMessageLog.class));
    }

    @Test
    public void testCheckDuplicate_true() {
        Mockito.when(userMessageLogDao.findByMessageId(Mockito.eq("1234"), Mockito.eq(MSHRole.RECEIVING))).thenReturn(userMessageLog);
        UserMessage userMessage1 = new UserMessage();
        userMessage1.setMessageId("1234");
        Assertions.assertTrue(userMessageHandlerService.checkDuplicate(userMessage1), "Expecting match in duplicate check");
        Mockito.verify(userMessageLogDao).findByMessageId(Mockito.eq("1234"), Mockito.eq(MSHRole.RECEIVING));
    }

    @Test
    public void testCheckDuplicate_false() {
        Mockito.when(userMessageLogDao.findByMessageId(Mockito.eq("4567"), Mockito.eq(MSHRole.RECEIVING))).thenReturn(null);
        UserMessage userMessage2 = new UserMessage();
        userMessage2.setMessageId("4567");
        Assertions.assertFalse(userMessageHandlerService.checkDuplicate(userMessage2), "Expecting not duplicate result");
        Mockito.verify(userMessageLogDao).findByMessageId(Mockito.eq("4567"), Mockito.eq(MSHRole.RECEIVING));
    }

    protected UserMessage createSampleUserMessage() {
        UserMessage userMessage = new UserMessage();

        ServiceEntity service1 = new ServiceEntity();
        service1.setValue("bdx:noprocess");
        service1.setType("tc1");
        userMessage.setService(service1);

        ActionEntity action = new ActionEntity();
        action.setValue("TC1Leg1");
        userMessage.setAction(action);

        AgreementRefEntity agreementRef1 = new AgreementRefEntity();
        agreementRef1.setValue("");
        agreementRef1.setType("");
        userMessage.setAgreementRef(agreementRef1);

        HashSet<MessageProperty> messageProperties = new HashSet<>();
        messageProperties.add(createMessageProperty("originalSender", "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1"));
        messageProperties.add(createMessageProperty("finalRecipient", FINAL_RECEIPIENT_VALUE));
        userMessage.setMessageProperties(messageProperties);
        PartyInfo partyInfo = new PartyInfo();

        From from = new From();
        PartyRole role = getPartyRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");
        from.setFromRole(role);

        PartyId sender = new PartyId();
        sender.setValue(BLUE);
        sender.setType(DEF_PARTY_TYPE);
        from.setFromPartyId(sender);
        partyInfo.setFrom(from);

        To to = new To();
        to.setToRole(getPartyRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver"));

        PartyId receiver = new PartyId();
        receiver.setValue(RED);
        receiver.setType(DEF_PARTY_TYPE);
        to.setToPartyId(receiver);
        partyInfo.setTo(to);

        userMessage.setPartyInfo(partyInfo);

//        PayloadInfo payloadInfo = new PayloadInfo();
//        PartInfo partInfo = new PartInfo();
//        partInfo.setHref("cid:message");
//
//        PartProperties partProperties = new PartProperties();
//        partProperties.getProperty().add(createProperty("text/xml", "MimeType"));
//        HashSet<PartProperty> partProperties1 = new HashSet<>();
//        partProperties1.add(new PartProperty())
//        partInfo.setPartProperties(partProperties1);

//        payloadInfo.getPartInfo().add(partInfo);
//        userMessage.setPayloadInfo(payloadInfo);
        return userMessage;
    }

    private PartyRole getPartyRole(String value) {
        PartyRole role = new PartyRole();
        role.setValue(value);
        return role;
    }

    @Test
    public void testHandleIncomingSourceMessage() throws Exception {
        boolean messageExists = false;
        String backendName = "mybackend";
        Mockito.when(userMessage.getMessageId()).thenReturn("messageID");
        Mockito.when(routingService.getMatchingBackendFilter(userMessage)).thenReturn(matchingBackendFilter);
        Mockito.when(matchingBackendFilter.getBackendName()).thenReturn(backendName);
        Mockito.doReturn("persists").when(userMessageHandlerService).persistReceivedSourceMessage(
                Mockito.eq(request), Mockito.eq(legConfiguration), Mockito.eq(exchangeConfig), Mockito.eq(ProcessingType.PUSH),
                Mockito.isNull(), Mockito.eq(backendName), Mockito.eq(userMessage), Mockito.isNull(), Mockito.isNull(), Mockito.isNull()
        );

        userMessageHandlerService.handleIncomingSourceMessage(legConfiguration, exchangeConfig, ProcessingType.PUSH, request, userMessage, null, messageExists, null);

        Mockito.verify(partInfoService).checkPartInfoCharset(userMessage, null);
        Mockito.verify(soapUtil).logMessage(request);
        Mockito.verify(messagePropertyValidator).validate(userMessage, MSHRole.RECEIVING);
    }

    @Test
    public void testPersistReceivedSourceMessage() throws Exception {
        String backendName = "mybackend";
        Mockito.doReturn("received").when(userMessageHandlerService).saveReceivedMessage(
                Mockito.eq(request), Mockito.eq(legConfiguration), Mockito.eq(exchangeConfig), Mockito.eq(ProcessingType.PUSH),
                Mockito.eq(ebms3MessageFragmentType), Mockito.eq(backendName), Mockito.eq(userMessage), Mockito.isNull(), Mockito.isNull(), Mockito.any(), Mockito.isNull()
        );

        userMessageHandlerService.persistReceivedSourceMessage(request, legConfiguration, exchangeConfig, ProcessingType.PUSH, ebms3MessageFragmentType, backendName, userMessage, null, null, null);

        Mockito.verify(userMessage).setSourceMessage(true);
    }

    @Test
    public void testSaveReceivedMessage_exceptionCompressionException() throws Exception {
        String backendName = "mybackend";
        String messageId = "123";
        Mockito.when(userMessage.getMessageId()).thenReturn(messageId);
        Mockito.doThrow(new CompressionException()).when(messagingService)
                .storeMessagePayloads(userMessage, null, MSHRole.RECEIVING, legConfiguration, backendName);

        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () ->
                userMessageHandlerService.saveReceivedMessage(request, legConfiguration, exchangeConfig, ProcessingType.PUSH, null, backendName, userMessage, null, null, () -> {}, null)
        );
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0303, thrown.getEbMS3ErrorCode());

        Mockito.verify(payloadProfileValidator, Mockito.times(1)).validate(userMessage, null, legConfiguration);
        Mockito.verify(propertyProfileValidator, Mockito.times(1)).validate(userMessage, legConfiguration);
    }

    @Test
    public void testSaveReceivedMessage_exceptionInvalidPayloadSizeException_persisted() throws Exception {
        String backendName = "mybackend";
        String messageId = "123";
        Mockito.when(userMessage.getMessageId()).thenReturn(messageId);
        Mockito.doThrow(new InvalidPayloadSizeException("ERROR")).when(messagingService)
                .storeMessagePayloads(userMessage, null, MSHRole.RECEIVING, legConfiguration, backendName);
        PayloadProfile payloadProfile = Mockito.mock(PayloadProfile.class);
        Mockito.when(legConfiguration.getPayloadProfile()).thenReturn(payloadProfile);
        Mockito.when(payloadProfile.getMaxSize()).thenReturn(10L);
        Mockito.when(payloadProfile.getName()).thenReturn("payloadProfileName");
        DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = Mockito.mock(DomibusPayloadManagerSpi.class);
        Mockito.when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(domibusPayloadManagerSpiForCurrentDomain);
        Mockito.when(domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase()).thenReturn(false);

        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () ->
                userMessageHandlerService.saveReceivedMessage(request, legConfiguration, exchangeConfig, ProcessingType.PUSH, null, backendName, userMessage, null, null, () -> {}, null)
        );
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, thrown.getEbMS3ErrorCode());

        Mockito.verify(payloadProfileValidator, Mockito.times(1)).validate(userMessage, null, legConfiguration);
        Mockito.verify(propertyProfileValidator, Mockito.times(1)).validate(userMessage, legConfiguration);
        Mockito.verify(partInfoService, Mockito.times(1)).clearFileSystemPayloadsPartInfo(null);
    }

    @Test
    public void testSaveReceivedMessage_exceptionInvalidPayloadSizeException_NotPersisted() throws Exception {
        String backendName = "mybackend";
        String messageId = "123";
        Mockito.when(userMessage.getMessageId()).thenReturn(messageId);
        Mockito.doThrow(new InvalidPayloadSizeException("ERROR")).when(messagingService)
                .storeMessagePayloads(userMessage, null, MSHRole.RECEIVING, legConfiguration, backendName);
        PayloadProfile payloadProfile = Mockito.mock(PayloadProfile.class);
        Mockito.when(legConfiguration.getPayloadProfile()).thenReturn(payloadProfile);
        Mockito.when(payloadProfile.getMaxSize()).thenReturn(10L);
        Mockito.when(payloadProfile.getName()).thenReturn("payloadProfileName");
        DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = Mockito.mock(DomibusPayloadManagerSpi.class);
        Mockito.when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(domibusPayloadManagerSpiForCurrentDomain);
        Mockito.when(domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase()).thenReturn(true);

        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () ->
                userMessageHandlerService.saveReceivedMessage(request, legConfiguration, exchangeConfig, ProcessingType.PUSH, null, backendName, userMessage, null, null, () -> {}, null)
        );
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, thrown.getEbMS3ErrorCode());

        Mockito.verify(payloadProfileValidator, Mockito.times(1)).validate(userMessage, null, legConfiguration);
        Mockito.verify(propertyProfileValidator, Mockito.times(1)).validate(userMessage, legConfiguration);
        Mockito.verify(partInfoService, Mockito.never()).clearFileSystemPayloadsPartInfo(Mockito.any());
    }


    @Test
    public void testHandleMessageFragmentWithGroupAlreadyExisting() throws Exception {
        Mockito.when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        Mockito.when(messageGroupDao.findByGroupId("groupId")).thenReturn(messageGroupEntity);
        Mockito.doNothing().when(userMessageHandlerService).validateUserMessageFragment(userMessage, messageGroupEntity, ebms3MessageFragmentType, legConfiguration);
        Mockito.when(ebms3MessageFragmentType.getFragmentNum()).thenReturn(41L);

        userMessageHandlerService.handleMessageFragment(userMessage, ebms3MessageFragmentType, legConfiguration, ProcessingType.PUSH);
        // No exception expected, no further verification required
    }

    @Test
    public void testHandleMessageFragment_createMessageGroup() throws EbMS3Exception {
        Mockito.when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        Mockito.when(messageGroupDao.findByGroupId("groupId")).thenReturn(null);
        Mockito.when(ebms3MessageFragmentType.getMessageHeader()).thenReturn(ebms3MessageHeaderType);
        Mockito.when(ebms3MessageHeaderType.getStart()).thenReturn("Start");
        Mockito.when(ebms3MessageHeaderType.getBoundary()).thenReturn("Boundary");
        Mockito.when(ebms3MessageFragmentType.getAction()).thenReturn("action");
        Mockito.when(ebms3MessageFragmentType.getCompressionAlgorithm()).thenReturn("compressionAlgorithm");
        Mockito.when(ebms3MessageFragmentType.getMessageSize()).thenReturn(BigInteger.TEN);
        Mockito.when(ebms3MessageFragmentType.getCompressedMessageSize()).thenReturn(BigInteger.TEN);
        Mockito.when(ebms3MessageFragmentType.getFragmentCount()).thenReturn(5L);
        Mockito.doNothing().when(userMessageHandlerService).validateUserMessageFragment(Mockito.eq(userMessage), Mockito.any(), Mockito.eq(ebms3MessageFragmentType), Mockito.eq(legConfiguration));
        Mockito.when(ebms3MessageFragmentType.getFragmentNum()).thenReturn(41L);

        userMessageHandlerService.handleMessageFragment(userMessage, ebms3MessageFragmentType, legConfiguration, ProcessingType.PUSH);

        Mockito.verify(messageGroupDao, Mockito.times(1)).create(Mockito.any(MessageGroupEntity.class));
    }

    @Test
    public void testValidateUserMessageFragmentWithNoSplittingConfigured() {
        Mockito.when(legConfiguration.getSplitting()).thenReturn(null);
        Mockito.when(legConfiguration.getName()).thenReturn("legName");
        Mockito.when(userMessage.getMessageId()).thenReturn("messageId");
        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () -> userMessageHandlerService.validateUserMessageFragment(userMessage, messageGroupEntity, ebms3MessageFragmentType, legConfiguration));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0002, thrown.getEbMS3ErrorCode());
    }

    @Test
    public void testValidateUserMessageFragmentWithDatabaseStorage() throws Exception {
        Splitting splitting = Mockito.mock(Splitting.class);
        DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = Mockito.mock(DomibusPayloadManagerSpi.class);
        Mockito.when(legConfiguration.getSplitting()).thenReturn(splitting);
        Mockito.when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(domibusPayloadManagerSpiForCurrentDomain);
        Mockito.when(domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase()).thenReturn(true);
        Mockito.when(userMessage.getMessageId()).thenReturn("messageId");
        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () -> userMessageHandlerService.validateUserMessageFragment(userMessage, messageGroupEntity, ebms3MessageFragmentType, legConfiguration));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0002, thrown.getEbMS3ErrorCode());
    }

    private void stubPayloadsNotStoredInDatabase() {
        DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = Mockito.mock(DomibusPayloadManagerSpi.class);
        Mockito.when(domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain()).thenReturn(domibusPayloadManagerSpiForCurrentDomain);
        Mockito.when(domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase()).thenReturn(false);
    }

    @Test
    public void testValidateUserMessageFragmentWithRejectedGroup() throws Exception {
        Splitting splitting = Mockito.mock(Splitting.class);
        Mockito.when(legConfiguration.getSplitting()).thenReturn(splitting);
        stubPayloadsNotStoredInDatabase();
        Mockito.when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        Mockito.when(messageGroupEntity.getExpired()).thenReturn(false);
        Mockito.when(messageGroupEntity.getRejected()).thenReturn(true);
        Mockito.when(userMessage.getMessageId()).thenReturn("messageId");
        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () -> userMessageHandlerService.validateUserMessageFragment(userMessage, messageGroupEntity, ebms3MessageFragmentType, legConfiguration));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0040, thrown.getEbMS3ErrorCode());
    }

    @Test
    public void testValidateUserMessageFragmentWithExpired() throws Exception {
        Splitting splitting = Mockito.mock(Splitting.class);
        Mockito.when(legConfiguration.getSplitting()).thenReturn(splitting);
        stubPayloadsNotStoredInDatabase();
        Mockito.when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        Mockito.when(messageGroupEntity.getExpired()).thenReturn(true);
        Mockito.when(userMessage.getMessageId()).thenReturn("messageId");
        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () -> userMessageHandlerService.validateUserMessageFragment(userMessage, messageGroupEntity, ebms3MessageFragmentType, legConfiguration));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0051, thrown.getEbMS3ErrorCode());
    }

    @Test
    public void testValidateUserMessageFragmentNoMessageGroupEntity() throws Exception {
        Splitting splitting = Mockito.mock(Splitting.class);
        Mockito.when(legConfiguration.getSplitting()).thenReturn(splitting);
        stubPayloadsNotStoredInDatabase();
        Mockito.when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        Mockito.when(userMessage.getMessageId()).thenReturn("messageId");
        userMessageHandlerService.validateUserMessageFragment(userMessage, null, ebms3MessageFragmentType, legConfiguration);
        // No exception expected
    }

    @Test
    public void testValidateUserMessageFragment_ok() throws Exception {
        Splitting splitting = Mockito.mock(Splitting.class);
        Mockito.when(legConfiguration.getSplitting()).thenReturn(splitting);
        stubPayloadsNotStoredInDatabase();
        Mockito.when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        Mockito.when(messageGroupEntity.getRejected()).thenReturn(false);
        Mockito.when(messageGroupEntity.getExpired()).thenReturn(false);
        Mockito.when(messageGroupEntity.getFragmentCount()).thenReturn(null);
        userMessageHandlerService.validateUserMessageFragment(userMessage, messageGroupEntity, ebms3MessageFragmentType, legConfiguration);
        // No exception expected
    }

    @Test
    public void testValidateUserMessageFragmentWithWrongFragmentsCount() throws Exception {
        Splitting splitting = Mockito.mock(Splitting.class);
        long totalFragmentCount = 5;
        Mockito.when(legConfiguration.getSplitting()).thenReturn(splitting);
        stubPayloadsNotStoredInDatabase();
        Mockito.when(ebms3MessageFragmentType.getGroupId()).thenReturn("groupId");
        Mockito.when(messageGroupEntity.getRejected()).thenReturn(false);
        Mockito.when(messageGroupEntity.getExpired()).thenReturn(false);
        Mockito.when(messageGroupEntity.getFragmentCount()).thenReturn(totalFragmentCount);
        Mockito.when(ebms3MessageFragmentType.getFragmentCount()).thenReturn(7L);
        Mockito.when(userMessage.getMessageId()).thenReturn("messageId");
        EbMS3Exception thrown = Assertions.assertThrows(EbMS3Exception.class, () -> userMessageHandlerService.validateUserMessageFragment(userMessage, messageGroupEntity, ebms3MessageFragmentType, legConfiguration));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0048, thrown.getEbMS3ErrorCode());
    }

    @Test
    public void handleNewSourceUserMessageTest() throws Exception {
        boolean messageExists = true;
        Mockito.when(userMessage.getMessageId()).thenReturn("TestMessageId");
        Mockito.when(pModeProvider.getLegConfigurationByName(LEG)).thenReturn(legConfiguration);
        ReceptionAwareness receptionAwareness = Mockito.mock(ReceptionAwareness.class);
        Mockito.when(legConfiguration.getReceptionAwareness()).thenReturn(receptionAwareness);
        Mockito.when(receptionAwareness.getDuplicateDetection()).thenReturn(true);
        Mockito.when(userMessageLogDao.findByMessageId(Mockito.eq("TestMessageId"), Mockito.eq(MSHRole.RECEIVING))).thenReturn(new UserMessageLog());
        userMessageHandlerService.handleNewSourceUserMessage(exchangeConfig, ProcessingType.PUSH, request, userMessage, null, null);
        Mockito.verify(partInfoService, Mockito.times(1)).checkPartInfoCharset(userMessage, null);
        Mockito.verify(userMessageHandlerService, Mockito.times(1)).handleIncomingSourceMessage(legConfiguration, exchangeConfig, ProcessingType.PUSH, request, userMessage, null, messageExists, null);
        Mockito.verify(soapUtil).logMessage(request);
        Mockito.verify(messagePropertyValidator).validate(userMessage, MSHRole.RECEIVING);
    }

}
