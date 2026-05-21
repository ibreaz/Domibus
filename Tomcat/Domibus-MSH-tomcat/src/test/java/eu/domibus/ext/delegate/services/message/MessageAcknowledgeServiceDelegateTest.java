package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.message.acknowledge.MessageAcknowledgeService;
import eu.domibus.api.message.acknowledge.MessageAcknowledgement;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.ext.delegate.mapper.MessageExtMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author  migueti, Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageAcknowledgeServiceDelegateTest {

    @InjectMocks
    MessageAcknowledgeServiceDelegate messageAcknowledgeServiceDelegate;

    @Mock
    MessageAcknowledgeService messageAcknowledgeService;

    @Mock
    MessageExtMapper messageExtMapper;

    @Mock
    UserMessageService userMessageService;

    @Mock
    UserMessageSecurityService userMessageSecurityService;

    @Test
    public void testAcknowledgeMessageDelivered() {
        final String messageId = "1";
        final Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());
        final Map<String, String> properties = new HashMap<>();
        properties.put("prop1", "value1");

        final MessageAcknowledgement messageAcknowledgement = new MessageAcknowledgement();

        when(messageAcknowledgeService.acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, properties, true)).thenReturn(messageAcknowledgement);

        messageAcknowledgeServiceDelegate.acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, properties);
        verify(messageAcknowledgeService).acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, properties, true);
        verify(messageExtMapper).messageAcknowledgementToMessageAcknowledgementDTO(messageAcknowledgement);
    }

    @Test
    public void testAcknowledgeMessageDeliveredWithNoProperties() {
        final String messageId = "1";
        final Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());

        messageAcknowledgeServiceDelegate.acknowledgeMessageDeliveredWithUnsecureLoginAllowed(messageId, acknowledgeTimestamp, true);
        verify(messageAcknowledgeService).acknowledgeMessageDelivered(messageId, acknowledgeTimestamp, null, true);
    }

    @Test
    public void testGetAcknowledgeMessages() {
        final String messageId = "1";
        final List<MessageAcknowledgement> messageAcknowledgements = new ArrayList<>();
        messageAcknowledgements.add(new MessageAcknowledgement());
        messageAcknowledgements.add(new MessageAcknowledgement());
        when(messageAcknowledgeService.getAcknowledgedMessages(messageId)).thenReturn(messageAcknowledgements);

        messageAcknowledgeServiceDelegate.getAcknowledgedMessages(messageId);
        verify(userMessageSecurityService).checkMessageAuthorization(messageId, MSHRole.RECEIVING);
        verify(messageExtMapper).messageAcknowledgementToMessageAcknowledgementDTO(messageAcknowledgements);
    }
}
