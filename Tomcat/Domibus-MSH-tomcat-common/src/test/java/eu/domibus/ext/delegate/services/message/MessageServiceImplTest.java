package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.util.DomibusStringUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Sebastian-Ion TINCU
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageServiceImplTest {

    @Mock
    private DomibusStringUtil domibusStringUtil;
    @Mock
    private UserMessageService userMessageService;

    private MessageServiceImpl messageService = new MessageServiceImpl(domibusStringUtil, userMessageService);

    @Test
    public void trimsTheMessageIdWhenCleaningIt() {
        String messageId = " \n\t -Dom137--  \t\n ";

        String trimmedMessageId = messageService.cleanMessageIdentifier(messageId);

        Assertions.assertEquals("-Dom137--", trimmedMessageId, "Should have trimmed control characters at the beginning and the end of the message identifier when cleaning it");
    }

    @Test
    public void doesNothingToTheMessageIdMissingControlCharactersWhenCleaningIt() {
        String messageId = "-Dom138--";

        String trimmedMessageId = messageService.cleanMessageIdentifier(messageId);

        Assertions.assertEquals("-Dom138--", trimmedMessageId, "Should have returned the message as is when cleaning it if the message does not contain control characters");
    }

}
