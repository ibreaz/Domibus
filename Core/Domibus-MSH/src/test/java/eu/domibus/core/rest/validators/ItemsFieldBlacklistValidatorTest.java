package eu.domibus.core.rest.validators;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.web.rest.validators.ItemsWhiteListed;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.Mockito.when;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ItemsFieldBlacklistValidatorTest {
    @InjectMocks
    ItemsBlacklistValidator blacklistValidator;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    void testValidateWithEmptyWhitelist() {

        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn("%'\\/");

        blacklistValidator.init();

        String[] validValue = new String[]{"", "valid value", "also invalid value"};
        String[] invalidValue = new String[]{"", "valid value", "invalid value%", "invalid value/"};
        String[] emptyValue = new String[]{};

        ValidationResult actualValid = blacklistValidator.validate(validValue);
        ValidationResult actualInvalid = blacklistValidator.validate(invalidValue);
        ValidationResult emptyIsValid = blacklistValidator.validate(emptyValue);

        Assertions.assertTrue(actualValid.isValid());
        Assertions.assertFalse(actualInvalid.isValid());
        assertThat(actualInvalid.getForbiddenCharacters(), Matchers.containsInAnyOrder('%', '/'));
        Assertions.assertTrue(emptyIsValid.isValid());
    }

    @Test
    void testGetErrorMessage() {
        String actual = blacklistValidator.getErrorMessage();
        Assertions.assertEquals(ItemsWhiteListed.MESSAGE, actual);
    }

}
