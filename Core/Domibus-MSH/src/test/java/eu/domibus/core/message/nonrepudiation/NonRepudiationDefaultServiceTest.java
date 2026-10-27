package eu.domibus.core.message.nonrepudiation;

import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.RawEnvelopeDto;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.audit.envers.ModificationType;
import eu.domibus.core.logging.cxf.DomibusLoggingEventHelper;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class NonRepudiationDefaultServiceTest {

    @Spy
    @InjectMocks
    NonRepudiationDefaultService nonRepudiationService;

    @Mock
    SignalMessageRawService signalMessageRawService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Mock
    protected SoapUtil soapUtil;

    @Mock
    private SignalMessageDao signalMessageDao;

    @Mock
    private AuditService auditService;

    @Mock
    private SignalMessageRawEnvelopeDao signalMessageRawEnvelopeDao;

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    private DomibusLoggingEventHelper domibusLoggingEventHelper;


    @Test
    public void getUserMessageEnvelope_noMessage() {
        String messageId = "msgid";
        doThrow(new MessageNotFoundException(messageId)).when(nonRepudiationService).getUserMessageById(messageId, MSHRole.SENDING);

        Assertions.assertThrows(MessageNotFoundException.class, () -> nonRepudiationService.getUserMessageEnvelope(messageId, MSHRole.SENDING));

    }

    @Test
    public void getUserMessageEnvelope_noMessageEnvelope(@Mock UserMessage userMessage) {
        String messageId = "msgid";
        doReturn(userMessage).when(nonRepudiationService).getUserMessageById(messageId, MSHRole.SENDING);
        when(rawEnvelopeLogDao.findUserMessageEnvelopeById(userMessage.getEntityId())).thenReturn(null);

        String result = nonRepudiationService.getUserMessageEnvelope(messageId, MSHRole.SENDING);

        assertNull(result);
        verify(auditService, never()).addMessageEnvelopesDownloadedAudit(messageId, ModificationType.USER_MESSAGE_ENVELOPE_DOWNLOADED);
    }

    @Test
    public void getUserMessageEnvelope_ok(@Mock UserMessage userMessage, @Mock RawEnvelopeDto rawEnvelopeDto) {
        String messageId = "msgid", envelopContent = "content";
        doReturn(userMessage).when(nonRepudiationService).getUserMessageById(messageId, MSHRole.SENDING);
        when(rawEnvelopeLogDao.findUserMessageEnvelopeById(userMessage.getEntityId())).thenReturn(rawEnvelopeDto);
        when(rawEnvelopeDto.getRawXmlMessage()).thenReturn(envelopContent);

        String result = nonRepudiationService.getUserMessageEnvelope(messageId, MSHRole.SENDING);

        assertEquals(envelopContent, result);
        verify(auditService).addMessageEnvelopesDownloadedAudit(messageId, ModificationType.USER_MESSAGE_ENVELOPE_DOWNLOADED);
    }

    @Test
    public void getSignalMessageEnvelope_noMessage(@Mock UserMessage userMessage) {
        String userMessageId = "msgid";
        when(signalMessageRawEnvelopeDao.findSignalMessageByUserMessageId(userMessageId, MSHRole.RECEIVING)).thenReturn(null);
        when(userMessageDao.findByMessageId(userMessageId, MSHRole.RECEIVING)).thenReturn(userMessage);
        String result = nonRepudiationService.getSignalMessageEnvelope(userMessageId, MSHRole.RECEIVING);

        assertNull(result);
        verify(auditService, never()).addMessageEnvelopesDownloadedAudit(userMessageId, ModificationType.SIGNAL_MESSAGE_ENVELOPE_DOWNLOADED);
    }

    @Test
    public void getSignalMessageEnvelope_ok(@Mock RawEnvelopeDto rawEnvelopeDto) {
        String userMessageId = "msgid";
        String rawXml = "rawXml";
        when(signalMessageRawEnvelopeDao.findSignalMessageByUserMessageId(userMessageId, MSHRole.RECEIVING)).thenReturn(rawEnvelopeDto);
        when(rawEnvelopeDto.getRawXmlMessage()).thenReturn(rawXml);
        String result = nonRepudiationService.getSignalMessageEnvelope(userMessageId, MSHRole.RECEIVING);

        assertEquals(rawXml, result);
        verify(auditService).addMessageEnvelopesDownloadedAudit(userMessageId, ModificationType.SIGNAL_MESSAGE_ENVELOPE_DOWNLOADED);
    }

    @Test
    public void getMessageEnvelopes() {
        String userMessageId = "msgid", userMessageEnvelope = "userMessageEnvelope", signalEnvelope = "signalEnvelope";
        doReturn(userMessageEnvelope).when(nonRepudiationService).getUserMessageEnvelope(userMessageId, MSHRole.SENDING);
        doReturn(signalEnvelope).when(nonRepudiationService).getSignalMessageEnvelope(userMessageId, MSHRole.SENDING);

        Map<String, InputStream> result = nonRepudiationService.getMessageEnvelopes(userMessageId, MSHRole.SENDING);

        assertNotNull(result.get("user_message_envelope.xml"));
        assertNotNull(result.get("signal_message_envelope.xml"));
        assertEquals(2, result.size());
    }
}
