package eu.domibus.core.message.acknowledge;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageServiceHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageAcknowledgeDefaultServiceTest {

    @Spy
    @InjectMocks
    MessageAcknowledgeDefaultService messageAcknowledgeDefaultService;

    @Mock
    MessageAcknowledgementDao messageAcknowledgementDao;

    @Mock
    AuthUtils authUtils;

    @Mock
    MessageAcknowledgeConverter messageAcknowledgeConverter;

    @Mock
    UserMessageServiceHelper userMessageServiceHelper;

    @Mock
    MessageAcknowledgementPropertyDao messageAcknowledgementPropertyDao;

    @Mock
    UserMessageDao userMessageDao;

    @Test
    public void testAcknowledgeMessageDelivered(@Mock final MessageAcknowledgementEntity entity) {
        final String messageId = "1";
        final Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());
        final String finalRecipient = "C4";
        final Map<String, String> properties = new HashMap<>();
        properties.put("prop1", "value1");

        final UserMessage userMessage = new UserMessage();
        final String localAccessPointId = "C3";
        doReturn(userMessage).when(messageAcknowledgeDefaultService).getUserMessage(messageId, MSHRole.RECEIVING);
        doReturn(localAccessPointId).when(messageAcknowledgeDefaultService).getLocalAccessPointId(userMessage);
        when(userMessageServiceHelper.getFinalRecipientValue(userMessage)).thenReturn(finalRecipient);

        messageAcknowledgeDefaultService.acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, properties, true);

        verify(messageAcknowledgeDefaultService).acknowledgeMessage(userMessage, acknowledgeTimestamp, localAccessPointId, finalRecipient, properties, true);
    }


    @Test
    public void testAcknowledgeMessageDeliveredWithNoProperties(@Mock final MessageAcknowledgementEntity entity) {
        final String messageId = "1";
        final Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());

        // the 2-arg overload delegates to the 4-arg one, which is what this test asserts
        doReturn(null).when(messageAcknowledgeDefaultService).acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, null, true);

        messageAcknowledgeDefaultService.acknowledgeMessageDelivered(messageId, acknowledgeTimestamp);
        verify(messageAcknowledgeDefaultService).acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, null, true);
        verify(messageAcknowledgeDefaultService).acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, null, true);
    }

    @Test
    public void testAcknowledgeMessageProcessed(@Mock final MessageAcknowledgementEntity entity) {
        final UserMessage userMessage = new UserMessage();
        final String localAccessPointId = "C3";

        final String messageId = "1";
        final Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());
        final String finalRecipient = "C4";
        final Map<String, String> properties = new HashMap<>();
        properties.put("prop1", "value1");
        doReturn(userMessage).when(messageAcknowledgeDefaultService).getUserMessage(messageId, MSHRole.RECEIVING);
        doReturn(localAccessPointId).when(messageAcknowledgeDefaultService).getLocalAccessPointId(userMessage);
        when(userMessageServiceHelper.getFinalRecipientValue(userMessage)).thenReturn(finalRecipient);

        messageAcknowledgeDefaultService.acknowledgeMessageProcessed(messageId, acknowledgeTimestamp, properties);

        verify(messageAcknowledgeDefaultService).acknowledgeMessage(userMessage, acknowledgeTimestamp, finalRecipient, localAccessPointId, properties, true);
    }

    @Test
    public void testGetAcknowledgedMessages() {
        final String messageId = "1";
        final List<MessageAcknowledgementEntity> messageAcknowledgements = new ArrayList<>();
        messageAcknowledgements.add(new MessageAcknowledgementEntity());
        messageAcknowledgements.add(new MessageAcknowledgementEntity());
        when(messageAcknowledgementDao.findByMessageId(messageId, MSHRole.RECEIVING)).thenReturn(messageAcknowledgements);

        messageAcknowledgeDefaultService.getAcknowledgedMessages(messageId);
        verify(messageAcknowledgeConverter).convert(messageAcknowledgements);
    }

    @Test
    public void testAcknowledgeMessage(@Mock final UserMessage userMessage,
            @Mock final MessageAcknowledgementEntity entity) {
        final String messageId = "1";
        final Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());
        final String from = "C3";
        final String to = "C4";
        final Map<String, String> properties = new HashMap<>();
        properties.put("prop1", "value1");
        final String user = "baciuco";
        when(authUtils.getAuthenticatedUser()).thenReturn(user);
        when(messageAcknowledgeConverter.create(user, userMessage, acknowledgeTimestamp, from, to)).thenReturn(entity);

        messageAcknowledgeDefaultService.acknowledgeMessage(userMessage, acknowledgeTimestamp, from, to, properties, true);
        verify(messageAcknowledgementDao).create(entity);
        verify(messageAcknowledgeConverter).convert(entity, properties);
    }
}
