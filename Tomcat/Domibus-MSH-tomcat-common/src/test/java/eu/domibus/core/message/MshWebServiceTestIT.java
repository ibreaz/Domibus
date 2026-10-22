package eu.domibus.core.message;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.message.SignalMessageSoapEnvelopeSpiDelegate;
import eu.domibus.api.message.SoapMessageMetadata;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.routing.BackendFilter;
import eu.domibus.common.NotificationType;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.nonrepudiation.SignalMessageRawEnvelopeDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.plugin.BackendConnectorHelper;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.plugin.routing.RoutingService;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.notification.PluginAsyncNotificationConfiguration;
import eu.domibus.test.SoapMessageSecurityUtil;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jms.UncategorizedJmsException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import jakarta.jms.Queue;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.xml.soap.SOAPMessage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MshWebServiceTestIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MshWebServiceTestIT.class);

    @Autowired
    BackendConnectorProvider backendConnectorProvider;

    @Autowired
    MSHWebservice mshWebserviceTest;

    @Autowired
    MessageUtil messageUtil;

    @Autowired
    SoapMessageSecurityUtil soapMessageSecurityUtil;

    @Autowired
    SoapSampleUtil soapSampleUtil;

    @Autowired
    UserMessageDao userMessageDao;

    @Autowired
    protected UserMessageLogDefaultService userMessageLogService;

    @Autowired
    protected UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Autowired
    protected SignalMessageDao signalMessageDao;

    @Autowired
    protected SignalMessageLogDao signalMessageLogDao;

    @Autowired
    protected ReceiptDao receiptDao;

    @Autowired
    NonRepudiationService nonRepudiationService;

    @Autowired
    protected SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao;

    @Autowired
    protected SoapUtil soapUtil;

    @Autowired
    protected UserMessageLogDao userMessageLogDao;

    @Autowired
    protected RoutingService routingService;

    @Autowired
    protected BackendConnectorHelper backendConnectorHelper;

    @Autowired
    protected PluginAsyncNotificationConfiguration pluginAsyncNotificationConfiguration;

    @Autowired
    protected BackendNotificationService backendNotificationService;

    @Mock
    private Queue queue;

    @BeforeEach
    public void before() throws IOException, XmlProcessingException {
        uploadPMode();
    }

    @Test
    public void testDuplicateDetection() throws Exception {
        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);

        String filename = "SOAPMessage2.xml";
        String messageId = "43bb6883-77d2-4a41-bac4-52a485d50084@domibus.eu";
        SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage(filename, messageId);
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);

        SOAPMessage soapResponse = mshWebserviceTest.invoke(soapMessage);
        final Ebms3Messaging ebms3Messaging = messageUtil.getMessagingWithDom(soapResponse);
        assertNotNull(ebms3Messaging);
        final Ebms3SignalMessage firstSignalMessage = ebms3Messaging.getSignalMessage();

        //receive the same message again
        final SOAPMessage soapMessage1 = soapSampleUtil.createSOAPMessage(filename, messageId);
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage1);

        soapResponse = mshWebserviceTest.invoke(soapMessage1);


        final Ebms3Messaging secondEbms3Messaging = messageUtil.getMessagingWithDom(soapResponse);
        assertNotNull(secondEbms3Messaging);
        final Ebms3SignalMessage secondSignalMessage = secondEbms3Messaging.getSignalMessage();
        final Ebms3MessageInfo secondMessageInfo = secondSignalMessage.getMessageInfo();

        //check that the Signal refers to the original sent message(duplicate detection works)
        assertEquals(messageId, secondMessageInfo.getRefToMessageId());
        assertEquals(firstSignalMessage.getMessageInfo().getMessageId(), secondMessageInfo.getMessageId());
        final String firstReceipt = firstSignalMessage.getReceipt().getAny().iterator().next();
        final String secondReceipt = secondSignalMessage.getReceipt().getAny().iterator().next();
        assertEquals(firstReceipt, secondReceipt);

        itTestsService.deleteAllMessages(messageId);
    }

    @Test
    public void testMessagePersistedLoggedOnlyWhenTransactionIsCommitted() throws Exception {
        //GIVEN
        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);

        String filename = "SOAPMessage2.xml";
        String messageId = UUID.randomUUID() + "@domibus.eu";

        Logger messagePersistedLogger = (Logger) LoggerFactory.getLogger(UserMessagePersistedListener.class);
        ListAppender<ILoggingEvent> messagePersistedAppender = startMessagePersistedAppender(messagePersistedLogger);

        try {
            final SOAPMessage firstResponse = mshWebserviceTest.invoke(createSecuredSOAPMessage(filename, messageId));
            assertEquals(1, countMessagePersistedLogs(messagePersistedAppender), "the first message is committed and logged as persisted");

            //WHEN
            final SOAPMessage secondResponse = mshWebserviceTest.invoke(createSecuredSOAPMessage(filename, messageId));

            //THEN
            assertEquals(getSignalMessageId(firstResponse), getSignalMessageId(secondResponse), "the duplicate is answered with the receipt of the first message");
            assertEquals(1, countMessagePersistedLogs(messagePersistedAppender), "the duplicate is rolled back and not logged as persisted");
        } finally {
            messagePersistedLogger.detachAppender(messagePersistedAppender);
            itTestsService.deleteAllMessages(messageId);
        }
    }

    /**
     * Collects the entries logged by the listener that writes the message persisted business code.
     */
    protected ListAppender<ILoggingEvent> startMessagePersistedAppender(Logger messagePersistedLogger) {
        ListAppender<ILoggingEvent> messagePersistedAppender = new ListAppender<>();
        messagePersistedAppender.start();
        messagePersistedLogger.addAppender(messagePersistedAppender);
        return messagePersistedAppender;
    }

    protected long countMessagePersistedLogs(ListAppender<ILoggingEvent> messagePersistedAppender) {
        return messagePersistedAppender.list.stream()
                .filter(this::isMessagePersistedBusinessLog)
                .count();
    }

    protected boolean isMessagePersistedBusinessLog(ILoggingEvent loggingEvent) {
        if (loggingEvent.getMarkerList() == null || !loggingEvent.getMarkerList().contains(DomibusLogger.BUSINESS_MARKER)) {
            return false;
        }
        return loggingEvent.getFormattedMessage().contains(DomibusMessageCode.BUS_MESSAGE_PERSISTED.getCode());
    }

    protected SOAPMessage createSecuredSOAPMessage(String filename, String messageId) throws Exception {
        SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage(filename, messageId);
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);
        return soapMessage;
    }

    protected String getSignalMessageId(SOAPMessage soapResponse) throws Exception {
        final Ebms3Messaging ebms3Messaging = messageUtil.getMessagingWithDom(soapResponse);
        assertNotNull(ebms3Messaging);
        return ebms3Messaging.getSignalMessage().getMessageInfo().getMessageId();
    }

    @Test
    @Disabled // TODO: FGA 2023-06-22 make other tests fail with UncategorizedJmsException 'Expected Jms Error'
    public void testAsyncNotifInError() throws Exception {
        Object saveField = ReflectionTestUtils.getField(backendNotificationService, "jmsManager");

        try {
            ReflectionTestUtils.setField(backendNotificationService, "jmsManager", new JMSManagerImpl() {
                public void sendMessageToQueue(JmsMessage message, Queue destination) {
                    throw new UncategorizedJmsException("Expected Jms Error");
                }
            });

            BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
            when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);
            when(backendConnectorHelper.getRequiredNotificationTypeList(backendConnector)).thenReturn(Arrays.asList(NotificationType.MESSAGE_RECEIVED));
            BackendFilter backendFilter = Mockito.mock(BackendFilter.class);
            when(routingService.getMatchingBackendFilter(any(UserMessage.class))).thenReturn(backendFilter);
            when(backendFilter.getBackendName()).thenReturn("jmsPlugin");
            when(pluginAsyncNotificationConfiguration.getBackendConnector()).thenReturn(backendConnectorMock);
            when(pluginAsyncNotificationConfiguration.getQueueName()).thenReturn("notificationQueue");
            when(pluginAsyncNotificationConfiguration.getBackendNotificationQueue()).thenReturn(queue);

            String filename = "SOAPMessage2.xml";
            String messageId = UUID.randomUUID() + "@domibus.eu";
            try {
                mshWebserviceTest.invoke(soapSampleUtil.createSOAPMessage(filename, messageId));
                fail();
            } catch (RuntimeException e) {
                //do nothing
            } catch (Exception e) {
                //do nothing
            }

            UserMessageLog byMessageId = userMessageLogService.findByMessageId(messageId, MSHRole.RECEIVING);

            assertNull(byMessageId);
        } finally {
            ReflectionTestUtils.setField(backendNotificationService, "jmsManager", saveField);
        }
    }

    @Test
    public void testGetStatusReceived() throws Exception {
        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);

        String filename = "SOAPMessage2.xml";
        String messageId = "43bb6883-77d2-4a41-bac4-52a485d50084@domibus.eu";
        SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage(filename, messageId);

        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);

        final SOAPMessage soapResponse = mshWebserviceTest.invoke(soapMessage);

        final Ebms3Messaging ebms3Messaging = messageUtil.getMessagingWithDom(soapResponse);
        assertNotNull(ebms3Messaging);
        final Ebms3SignalMessage signalMessage = ebms3Messaging.getSignalMessage();
        assertNotNull(signalMessage);
        final Ebms3MessageInfo messageInfo = signalMessage.getMessageInfo();
        assertNotNull(messageInfo);
        assertNotNull(messageInfo.getMessageId());
        assertNotNull(signalMessage.getReceipt());
        assertEquals(1, signalMessage.getReceipt().getAny().size());
        final String receipt = signalMessage.getReceipt().getAny().get(0);
        assertTrue(receipt.contains("ebbp:NonRepudiationInformation"));

        final UserMessage userMessage = userMessageDao.findByMessageId(messageId);
        assertNotNull(userMessage);
        assertEquals(messageId, userMessage.getMessageId());

        final UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(userMessage.getEntityId());
        assertNotNull(userMessageLog);
        assertEquals(MessageStatus.RECEIVED, userMessageLog.getMessageStatus());


        final SignalMessage dbSignalMessage = signalMessageDao.findByUserMessageEntityId(userMessage.getEntityId());
        assertNotNull(dbSignalMessage);
        assertEquals(messageId, dbSignalMessage.getRefToMessageId());

        final SignalMessageLog signalMessageLog = signalMessageLogDao.read(dbSignalMessage.getEntityId());
        assertNotNull(signalMessageLog);

        final ReceiptEntity receiptEntity = receiptDao.read(dbSignalMessage.getEntityId());
        assertNotNull(receiptEntity);
        assertNotNull(receiptEntity.getRawXML());

        final UserMessageRaw userMessageRaw = rawEnvelopeLogDao.read(userMessage.getEntityId());
        assertNotNull(userMessageRaw);
        assertNotNull(userMessageRaw.getRawXML());

        String receivedUserMessageRawXml = new String(userMessageRaw.getRawXML(), StandardCharsets.UTF_8);

        final String expectedReceivedRawXml = IOUtils.toString(this.getClass().getClassLoader().getResourceAsStream("dataset/as4/mshwebserviceit-soapenvelope.xml"), StandardCharsets.UTF_8);
        assertEquals(StringUtils.normalizeSpace(expectedReceivedRawXml), StringUtils.normalizeSpace(receivedUserMessageRawXml));

        final String signalRawXml = nonRepudiationService.extractRawXMLMessage(soapResponse);
        nonRepudiationService.saveSignalMessageRawEnvelope(signalRawXml, userMessage.getEntityId());
        final SignalMessageRaw signalMessageRaw = signalMessageRawEnvelopeDao.read(userMessage.getEntityId());
        assertNotNull(signalMessageRaw);
        final String signalMessageRawString = new String(signalMessageRaw.getRawXML());
        LOG.info("signalMessageRawString [{}]", signalMessageRawString);

        final String expectedResponseRawXml = getExpectedResponseXml(signalMessageRawString);
        assertEquals(StringUtils.normalizeSpace(expectedResponseRawXml), StringUtils.normalizeSpace(signalMessageRawString));

        String rawXMLMessage = soapUtil.getRawXMLMessage(soapResponse);
        assertEquals(StringUtils.normalizeSpace(new String(signalMessageRaw.getRawXML(), StandardCharsets.UTF_8)), StringUtils.normalizeSpace(new String(rawXMLMessage.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8)));
        itTestsService.deleteAllMessages(messageId);
    }

    protected String getExpectedResponseXml(final String signalMessageRawString) throws IOException {
        final String expectedResponseRawXml = IOUtils.toString(this.getClass().getClassLoader().getResourceAsStream("dataset/as4/mshwebserviceit-soapenvelope-response.xml"), StandardCharsets.UTF_8);

        final String startString = "<eb3:Timestamp>";
        final String endString = "</eb3:MessageId>";
        final int startIndex = StringUtils.indexOf(signalMessageRawString, startString);
        final int endIndex = StringUtils.indexOf(signalMessageRawString, endString) + endString.length();

        final String toReplace = StringUtils.substring(signalMessageRawString, startIndex, endIndex);
        return StringUtils.replace(expectedResponseRawXml, "PLACEHOLDER_TIMESTAMP_MESSAGEID", toReplace);
    }

    @Transactional
    @Test
    public void testSPICallBeforeSigningAndEncryption() throws Exception {
        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);

        String filename = "SOAPMessage2.xml";
        String messageId = "43bb6883-77d2-4a41-bac4-52a485d50084@domibus.eu";
        SOAPMessage soapMessage = soapSampleUtil.createSOAPMessage(filename, messageId);
        soapMessageSecurityUtil.setEbms3MessagingWithSecurityProfileMetadata(soapMessage);

        final String contentType = "application/xml";
        soapMessage.setProperty(MessageConstants.HTTP_CONTENT_TYPE, contentType);
        final String protocolHeaders = "{'header1':'value1'}";
        soapMessage.setProperty(MessageConstants.HTTP_PROTOCOL_HEADERS, protocolHeaders);
        final String messageProperties = "{'property1':'propertyValue1'}";
        soapMessage.setProperty(MessageConstants.HTTP_MESSAGE_PROPERTIES, messageProperties);

        final String initialHttpHeaderMetadataActive = domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_HTTP_HEADER_METADATA_ACTIVE);
        domibusPropertyProvider.setBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_HTTP_HEADER_METADATA_ACTIVE, true);

        Object savedField = ReflectionTestUtils.getField(mshWebserviceTest, "signalMessageSoapEnvelopeSpiDelegate");

        try {
            ReflectionTestUtils.setField(mshWebserviceTest, "signalMessageSoapEnvelopeSpiDelegate", new SignalMessageSoapEnvelopeSpiDelegate() {
                @Override
                public SOAPMessage beforeSigningAndEncryption(SOAPMessage soapMessage,
                                                              SoapMessageMetadata soapMessageMetadata,
                                                              HttpServletRequest httpServletRequest,
                                                              HttpServletResponse httpServletResponse) {
                    assertNotNull(soapMessageMetadata);
                    assertEquals(contentType, soapMessageMetadata.getContentType());
                    assertEquals(protocolHeaders, soapMessageMetadata.getHttpProtocolHeadersJson());
                    assertEquals(messageProperties, soapMessageMetadata.getMessagePropertiesValueJson());
                    return soapMessage;
                }

                @Override
                public SOAPMessage afterReceiving(SOAPMessage responseMessage) {
                    return null;
                }
            });

            final SOAPMessage soapResponse = mshWebserviceTest.invoke(soapMessage);
        } finally {
            domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_HTTP_HEADER_METADATA_ACTIVE, initialHttpHeaderMetadataActive);
            ReflectionTestUtils.setField(mshWebserviceTest, "signalMessageSoapEnvelopeSpiDelegate", savedField);
            itTestsService.deleteAllMessages(messageId);
        }
    }
}
