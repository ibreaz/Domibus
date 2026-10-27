package eu.domibus.core.message.acknowledge;

import eu.domibus.api.message.acknowledge.MessageAcknowledgement;
import eu.domibus.api.model.UserMessage;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.sql.Timestamp;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageAcknowledgeDefaultConverterTest {

    @InjectMocks
    MessageAcknowledgeDefaultConverter messageAcknowledgeDefaultConverter;

    @Test
    public void testCreate(@Mock UserMessage userMessage) {
        String user = "baciuco";
        String messageId = "1";
        Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());
        String from = "C3";
        String to = "C4";

        final MessageAcknowledgementEntity messageAcknowledgementEntity = messageAcknowledgeDefaultConverter.create(user, userMessage, acknowledgeTimestamp, from, to);
        assertEquals(messageAcknowledgementEntity.getCreatedBy(), user);
        assertEquals(messageAcknowledgementEntity.getAcknowledgeDate(), acknowledgeTimestamp);
        assertEquals(messageAcknowledgementEntity.getFrom(), from);
        assertEquals(messageAcknowledgementEntity.getTo(), to);
    }

    @Test
    public void testConvert(@Mock UserMessage userMessage)  {
        String user = "baciuco";
        Timestamp acknowledgeTimestamp = new Timestamp(System.currentTimeMillis());
        String from = "C3";
        String to = "C4";

        final MessageAcknowledgementEntity messageAcknowledgementEntity = messageAcknowledgeDefaultConverter.create(user, userMessage, acknowledgeTimestamp, from, to);

        final MessageAcknowledgement converted = messageAcknowledgeDefaultConverter.convert(messageAcknowledgementEntity);
        assertEquals(messageAcknowledgementEntity.getCreatedBy(), converted.getCreateUser());
        assertEquals(messageAcknowledgementEntity.getAcknowledgeDate(), converted.getAcknowledgeDate());
        assertEquals(messageAcknowledgementEntity.getFrom(), converted.getFrom());
        assertEquals(messageAcknowledgementEntity.getTo(), converted.getTo());
    }
}
