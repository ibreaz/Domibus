package eu.domibus.core.rest.validators;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.validators.MessageIdWhiteListed;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_USER_INPUT_BLACK_LIST;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_USER_INPUT_WHITE_LIST;
import static org.mockito.Mockito.when;

/**
 * Covers EDELIVERY-17203 for request bodies: the restore-selected-failed-messages call carries the
 * message ids in the body, so the annotation must be honoured while walking the object graph.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageIdBodyBlacklistValidatorTest {

    @InjectMocks
    ObjectBlacklistValidator blacklistValidator;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    MessageIdParameterValidator messageIdParameterValidator;

    static class MessageEntry {
        @MessageIdWhiteListed
        String messageId;

        String comment;

        MessageEntry(String messageId, String comment) {
            this.messageId = messageId;
            this.comment = comment;
        }
    }

    @BeforeEach
    public void setUp() {
        // the same defaults the product ships: ~ is outside the whitelist and outside the blacklist
        when(domibusPropertyProvider.getProperty(DOMIBUS_USER_INPUT_WHITE_LIST)).thenReturn("^[\\w\\-\\.: @]*$");
        when(domibusPropertyProvider.getProperty(DOMIBUS_USER_INPUT_BLACK_LIST)).thenReturn("'\"(){}[];,+=%&*#<>/\\");
        blacklistValidator.reset();
    }

    @Test
    public void anAnnotatedFieldIsValidatedAgainstTheMessageIdPatternOnly() {
        when(messageIdParameterValidator.isValid("test~17203@domibus.eu")).thenReturn(true);

        ValidationResult result = blacklistValidator.validateWithEmptyWhitelist(
                List.of(new MessageEntry("test~17203@domibus.eu", "plain comment")), null);

        Assertions.assertTrue(result.isValid());
    }

    @Test
    public void anAnnotatedFieldIsStillRejectedWhenItBreaksThePattern() {
        when(messageIdParameterValidator.isValid("test£17203@domibus.eu")).thenReturn(false);
        when(messageIdParameterValidator.getErrorMessage("root[1]->messageId")).thenReturn("Invalid message id");

        ValidationResult result = blacklistValidator.validateWithEmptyWhitelist(
                List.of(new MessageEntry("test£17203@domibus.eu", "plain comment")), null);

        Assertions.assertTrue(result.isInvalid());
        Assertions.assertEquals("Invalid message id", blacklistValidator.getErrorMessage());
    }

    @Test
    public void theRemainingFieldsOfTheSameObjectAreStillWhitelistValidated() {
        when(messageIdParameterValidator.isValid("test~17203@domibus.eu")).thenReturn(true);

        ValidationResult result = blacklistValidator.validateWithEmptyWhitelist(
                List.of(new MessageEntry("test~17203@domibus.eu", "forbidden;=comment")), null);

        Assertions.assertTrue(result.isInvalid());
    }

    @Test
    public void withoutTheAnnotationTheSameValueIsRejected() {
        ValidationResult result = blacklistValidator.validateWithEmptyWhitelist(
                List.of("test~17203@domibus.eu"), null);

        Assertions.assertTrue(result.isInvalid());
    }
}
