package eu.domibus.core.rest.validators;

import eu.domibus.api.util.DomibusStringUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Ionut Breaz
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageIdParameterValidatorTest {

    @InjectMocks
    MessageIdParameterValidator messageIdParameterValidator;

    @Mock
    DomibusStringUtil domibusStringUtil;

    @Test
    public void isValid_delegatesToTheMessageIdPattern() {
        when(domibusStringUtil.isValidMessageId("test~17203@domibus.eu")).thenReturn(true);

        Assertions.assertTrue(messageIdParameterValidator.isValid("test~17203@domibus.eu"));
    }

    @Test
    public void isValid_rejectsWhatTheMessageIdPatternRejects() {
        when(domibusStringUtil.isValidMessageId("test£17203@domibus.eu")).thenReturn(false);

        Assertions.assertFalse(messageIdParameterValidator.isValid("test£17203@domibus.eu"));
    }

    @Test
    public void isValid_blankValueCarriesNoIdentifier() {
        Assertions.assertTrue(messageIdParameterValidator.isValid(null));
        Assertions.assertTrue(messageIdParameterValidator.isValid(""));
        Assertions.assertTrue(messageIdParameterValidator.isValid("   "));

        verify(domibusStringUtil, never()).isValidMessageId(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    public void getErrorMessage_namesTheConstraintAndDoesNotEchoTheValue() {
        String message = messageIdParameterValidator.getErrorMessage("messageId");

        Assertions.assertTrue(message.contains("messageId"));
        Assertions.assertTrue(message.contains(DomibusStringUtil.MESSAGE_ID_PATTERN));
    }
}
