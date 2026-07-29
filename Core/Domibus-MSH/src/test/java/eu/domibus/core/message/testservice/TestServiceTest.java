package eu.domibus.core.message.testservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.ebms3.Ebms3Constants;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.SignalMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.party.PartyService;
import eu.domibus.common.model.configuration.Agreement;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.dictionary.PartyIdDao;
import eu.domibus.core.message.retention.UserMessageDeletionService;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.monitoring.ConnectionMonitoringHelper;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.activation.DataSource;

import java.io.IOException;

import static org.mockito.Mockito.*;

/**
 * @author Sebastian-Ion TINCU
 */
@SuppressWarnings({"ConstantConditions", "SameParameterValue", "ResultOfMethodCallIgnored", "unused"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TestServiceTest {

    private static final String MESSAGE_PROPERTY_KEY_FINAL_RECIPIENT = (String) ReflectionTestUtils.getField(TestService.class, "MESSAGE_PROPERTY_KEY_FINAL_RECIPIENT");

    private static final String BACKEND_NAME = (String) ReflectionTestUtils.getField(TestService.class, "BACKEND_NAME");

    @InjectMocks
    private TestService testService;

    @Mock
    PartyIdDao partyIdDao;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private SignalMessageLogDao signalMessageLogDao;

    @Mock
    private UserMessageLog userMessageLog;

    @Mock
    private ErrorLogService errorLogService;

    @Mock
    private MessageSubmitter messageSubmitter;

    @Mock
    private SignalMessageDao signalMessageDao;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    UserMessageDeletionService deletionService;

    @Mock
    PartyService partyService;

    @Mock
    ConnectionMonitoringHelper connectionMonitoringHelper;


    @Mock
    private ObjectMapper gson;

    @Mock
    SignalMessage signalMessage;

    private String sender;

    private String receiver;

    // TODO Is the receiverType the same as the receiverPartyId?
    private String receiverType;

    private final Submission submission = new Submission();

    private Submission returnedSubmission;

    private String senderPartyId;

    private String receiverPartyId;

    private String serviceType;

    private String initiatorRole;

    private String responderRole;

    private Agreement agreement;

    private String messageId, returnedMessageId;

    private final String partyId = "test";

    private final String userMessageId = "testmessageid";

    @BeforeEach
    public void setUp() throws IOException {
        when(gson.readValue(anyString(), eq(Submission.class))).thenReturn(submission);
    }


    private void givenSender(String sender) {
        this.sender = sender;
    }

    private void givenReceiver(String receiver) {
        this.receiver = receiver;
    }

    private void givenReceiverType(String receiverType) {
        this.receiverType = receiverType;
    }

    private void givenSenderCorrectlySet() {
        givenSender("sender");
    }

    private void givenSenderPartyId(String partyId) {
        this.senderPartyId = partyId;
        when(pModeProvider.getPartyIdType(sender)).thenReturn(partyId);
    }

    private void givenReceiverPartyId(String partyId) {
        this.receiverPartyId = partyId;
        when(pModeProvider.getPartyIdType(receiver)).thenReturn(partyId);
    }

    private void givenServiceType(String serviceType) {
        this.serviceType = serviceType;
        when(pModeProvider.getServiceType(Ebms3Constants.TEST_SERVICE)).thenReturn(serviceType);
    }


    private void givenTheMessageIdentifier(String messageId) throws MessagingProcessingException {
        this.messageId = messageId;
        when(messageSubmitter.submit(submission, BACKEND_NAME)).thenReturn(messageId);
    }

    private void givenFinalRecipientMessagePropertyContainsInitialValue(String finalRecipient) {
        submission.addMessageProperty(MESSAGE_PROPERTY_KEY_FINAL_RECIPIENT, finalRecipient);
    }

    private void whenCreatingTheSubmissionMessageData() throws IOException {
        returnedSubmission = testService.createSubmission(sender, null, ProcessingType.PUSH);
    }

    private void whenSubmittingTheTestMessageNormallyWithoutDynamicDiscovery() throws Exception {
        returnedMessageId = testService.submitTest(sender, receiver);
    }

    private void whenSubmittingTheTestMessageWithDynamicDiscovery() throws Exception {
        returnedMessageId = testService.submitTestDynamicDiscovery(sender, receiver, receiverType);
    }

    private void thenThePayloadIsCorrectlyDefined() {
        Assertions.assertEquals(1, returnedSubmission.getPayloads().size(), "There should be only one payload");

        Submission.Payload payload = returnedSubmission.getPayloads().iterator().next();
        Assertions.assertEquals("cid:message", payload.getContentId(), "The content id should have been correctly defined");

        Assertions.assertTrue(payload.getPayloadProperties().contains(new Submission.TypedProperty("MimeType", "text/xml")), "The 'MimeType' payload property should have been correctly defined");

        DataSource dataSource = payload.getPayloadDatahandler().getDataSource();
        byte[] source = (byte[]) ReflectionTestUtils.getField(dataSource, "data");
        Assertions.assertArrayEquals("<?xml version=\"1.0\" encoding=\"UTF-8\"?><hello>world</hello>".getBytes(), source, "The payload content should have been correctly defined");
        Assertions.assertEquals("text/xml", dataSource.getContentType(), "The payload content type should have been correctly defined");
    }

    private void thenTheInitiatorPartyIsCorrectlyDefined() {
        Assertions.assertEquals(1, returnedSubmission.getFromParties().size(), "There should be only one initiator party");
        Assertions.assertEquals(new Submission.Party(sender, senderPartyId), returnedSubmission.getFromParties().iterator().next(), "The initiator party should have been correctly defined");
    }

    private void thenTheReceiverPartyIsCorrectlyDefinedInsideTheReceivingPartiesCollection() {
        Assertions.assertEquals(1, submission.getToParties().size(), "There should be only one receiver party");
        Assertions.assertEquals(new Submission.Party(receiver, receiverPartyId), submission.getToParties().iterator().next(), "The receiver party should have been correctly defined");
    }

    private void thenTheReceiverPartyIsCorrectlyDefinedInsideTheMessagePropertiesReplacingTheInitialValue() {
        Assertions.assertEquals(1, submission.getMessageProperties().size(), "There should be only one message property");
        Assertions.assertEquals(
                new Submission.TypedProperty(MESSAGE_PROPERTY_KEY_FINAL_RECIPIENT, receiver, receiverType), submission.getMessageProperties().iterator().next(), "The receiver party should have been correctly defined inside the message properties");
    }

    private void thenTheMessageIdentifierIsCorrectlyReturned() {
        Assertions.assertEquals(messageId, returnedMessageId, "The message identifier should have been correctly returned");
    }

    private void thenTheServiceTypeIsCorrectlyDefined() {
        Assertions.assertEquals(serviceType, returnedSubmission.getServiceType(), "The service type should have been correctly defined");
    }

    private void thenTheInitiatorRoleIsCorrectlyDefined() {
        Assertions.assertEquals(initiatorRole, returnedSubmission.getFromRole(), "The initiator role should have been correctly defined");
    }

    private void thenTheResponderRoleIsCorrectlyDefined() {
        Assertions.assertEquals(responderRole, returnedSubmission.getToRole(), "The responder role should have been correctly defined");
    }

    private void thenTheAgreementReferenceIsCorrectlyDefined() {
        Assertions.assertEquals(agreement.getValue(), returnedSubmission.getAgreementRef(), "The agreement reference should have been correctly defined");
    }

    private void thenTheConversationIdentifierIsCorrectlyDefined() {
        Assertions.assertEquals("1", returnedSubmission.getConversationId(), "The conversation identifier should have been correctly defined since it's required and the Access Point MUST set its value to \"1\" " +
                "according to section 4.3 of the [ebMS3CORE] specification");
    }
}
