package eu.domibus.core.rest.validators;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.web.rest.validators.FieldWhiteListed;
import org.apache.commons.collections4.CollectionUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_USER_INPUT_BLACK_LIST;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_USER_INPUT_WHITE_LIST;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class BaseBlacklistValidatorTest {

    @InjectMocks
    BaseBlacklistValidator<FieldWhiteListed, String> validator = new FieldBlacklistValidator();

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void testFindNonMatchingCharactersWithoutAdditionalPermittedList() {
        String inputValue = "the Dot and the Space should not pass...";
        Pattern whitelistPattern = Pattern.compile("\\w*");

        List<Character> result = validator.findNonMatchingCharacters(inputValue, whitelistPattern, null);
        Assertions.assertTrue(result.containsAll(Arrays.asList('.', ' ')));
    }

    @Test
    public void testFindNonMatchingCharactersWithAdditionalPermittedList() {
        String inputValue = "the Dot and the Space should now pass...";
        Pattern whitelistPattern = Pattern.compile("\\w*");
        String additionalWhitelist = " .";

        List<Character> result = validator.findNonMatchingCharacters(inputValue, whitelistPattern, additionalWhitelist);
        Assertions.assertTrue(CollectionUtils.isEmpty(result));
    }

    @Test
    public void testFindNonMatchingCharactersWithEmptyInput() {
        String inputValue = "";
        Pattern whitelistPattern = Pattern.compile("\\w*");
        String additionalWhitelist = " .";

        List<Character> result = validator.findNonMatchingCharacters(inputValue, whitelistPattern, additionalWhitelist);
        Assertions.assertTrue(CollectionUtils.isEmpty(result));
    }

    @Test
    public void testIsValidWhenValidationIsDisabled(@Mock ConstraintValidatorContext mockContext) {
        String testValue = "anyValue";
        boolean result = validator.isValid(testValue, mockContext);
        Assertions.assertEquals(true, result);
    }

    @Test
    public void testValidateWithEmptyWhitelistWithInvalidValue(@Mock ConstraintValidatorContext mockContext,
            @Mock ConstraintValidatorContext.ConstraintViolationBuilder mockBuilder) {
        String testValue = "'";
        when(domibusPropertyProvider.getProperty(DOMIBUS_USER_INPUT_WHITE_LIST)).thenReturn("\\w*");
        when(domibusPropertyProvider.getProperty(DOMIBUS_USER_INPUT_BLACK_LIST)).thenReturn("'\\u0022(){}[];,+=%&*#<>/");
        when(mockContext.buildConstraintViolationWithTemplate(any())).thenReturn(mockBuilder);
        validator.reset();

        boolean result = validator.isValid(testValue, mockContext);
        Assertions.assertEquals(false, result);
    }
}
