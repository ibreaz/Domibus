package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.model.*;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.UUID;

import static org.mockito.Mockito.when;

/**
 * @author Catalin Enache
 * @since 4.1.5
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessagePropertyValidatorTest {

    @InjectMocks
    MessagePropertyValidator messagePropertyValidator;

    @Test
    public void test_validate_MessageProperty_OK(final @Mock UserMessage userMessage,
            final @Mock MessageProperty property) throws Exception {

        when(userMessage.getMessageId()).thenReturn("message " + UUID.randomUUID());

        when(userMessage.getMessageProperties()).thenReturn(Collections.singleton(property));

        when(property.getName()).thenReturn("propName");

        when(property.getValue()).thenReturn("test");

        when(property.getType()).thenReturn("propType");

        messagePropertyValidator.validate(userMessage, MSHRole.SENDING);
    }

    @Test
    public void test_validate_MessageProperty_Exception(final @Mock UserMessage userMessage,
            final @Mock MessageProperty property) {

        when(userMessage.getMessageId()).thenReturn("message " + UUID.randomUUID());

        when(userMessage.getMessageProperties()).thenReturn(Collections.singleton(property));

        when(property.getName()).thenReturn("errorMsg");

        when(property.getValue()).thenReturn("An error was received from eTranslation service while processing the message id: 5f663af9-39ef-450b-aa3d-b7a33624368c@domibus.eu. The message says: Translation request must be text type, document path type or document base64 type and not several at a time.An error was received from eTranslation service while processing the message id: 5f663af9-39ef-450b-aa3d-b7a33624368c@domibus.eu. The message says: Translation request must be text type, document path type or document base64 type and not several at a time.An error was received from eTranslation service while processing the message id: 5f663af9-39ef-450b-aa3d-b7a33624368c@domibus.eu. The message says: Translation request must be text type, document path type or document base64 type and not several at a time. An error was received from eTranslation service while processing the message id: 5f663af9-39ef-450b-aa3d-b7a33624368c@domibus.eu. The message says: Translation request must be text type, document path type or document base64 type and not several at a time.");

        try {
            messagePropertyValidator.validate(userMessage, MSHRole.SENDING);
            Assertions.fail("exception expected");
        } catch (EbMS3Exception e) {
            Assertions.assertTrue(e.getMessage().contains("property has a value which exceeds 1024 characters size."));
        }
    }

    @Test
    public void test_validate_MessageProperty_Null(final @Mock UserMessage userMessage,
            final @Mock MessageProperty property) throws Exception {

        when(userMessage.getMessageId()).thenReturn("message " + UUID.randomUUID());

        when(userMessage.getMessageProperties()).thenReturn(Collections.singleton(property));

        when(property.getName()).thenReturn("propName");

        when(property.getValue()).thenReturn(null);

        when(property.getType()).thenReturn(null);

        messagePropertyValidator.validate(userMessage, MSHRole.SENDING);
    }
}
