package eu.domibus.core.message;

import eu.domibus.api.model.*;
import eu.domibus.core.message.signal.SignalMessageLogBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Federico Martini
 * @since 3.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageLogBuilderTest {

    @Test
    public void testSignalMessageLogResolver() {

        String messageId = "2809cef6-240f-4792-bec1-7cb300a34679@domibus.eu";

        // Builds the signal message log
        MessageStatusEntity messageStatus = new MessageStatusEntity();
        messageStatus.setMessageStatus(MessageStatus.ACKNOWLEDGED);
        MSHRoleEntity mshRole = new MSHRoleEntity();
        mshRole.setRole(MSHRole.RECEIVING);
        SignalMessage signalMessage = new SignalMessage();
        signalMessage.setSignalMessageId(messageId);
        SignalMessageLogBuilder smlBuilder = SignalMessageLogBuilder.create()
                .setSignalMessage(signalMessage)
                .setMessageStatus(messageStatus)
                .setMshRole(mshRole);

        SignalMessageLog signalMessageLog = smlBuilder.build();

        assertEquals(messageId, signalMessageLog.getSignalMessage().getSignalMessageId());
        assertEquals(MessageStatus.ACKNOWLEDGED, signalMessageLog.getMessageStatus().getMessageStatus());
        assertEquals(MSHRole.RECEIVING, signalMessageLog.getMshRole().getRole());
    }
}
