package eu.domibus.core.rest.validators;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.validators.CustomWhiteListed;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.validation.ValidationException;
import java.lang.annotation.Annotation;
import java.util.stream.Stream;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class FieldBlacklistValidatorTest {

    @InjectMocks
    FieldBlacklistValidator fieldBlacklistValidator;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @ParameterizedTest
    @CsvSource(value = {"abc.,true", "abc%,false", "EMPTY,true"}, emptyValue = "EMPTY")
    void shouldValidateWithEmptyWhitelistWhenBlacklistIsDefined(String testedValue, boolean expectedIsValid) {

        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn("%'\\/");

        fieldBlacklistValidator.initialize(null);

        ValidationResult actualValid = fieldBlacklistValidator.validate(testedValue);

        Assertions.assertEquals(expectedIsValid, actualValid.isValid());
    }

    @Test
    void shouldValidateWithEmptyWhitelistWhenBlacklistIsEmpty() {

        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn("");

        fieldBlacklistValidator.initialize(null);

        String invalidValue = "abc%";
        ValidationResult result = fieldBlacklistValidator.validateWithEmptyWhitelist(invalidValue, (CustomWhiteListed) null);

        Assertions.assertTrue(result.isValid());
    }

    @ParameterizedTest
    @CsvSource(value = {"abc.,false", "abc%,true"})
    void shouldThrowWhenInvalid(String testedValue, boolean expectedToThrow) {

        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.BLACKLIST_PROPERTY)).thenReturn("%'\\/");

        fieldBlacklistValidator.init();

        try {
            fieldBlacklistValidator.validateWithEmptyWhitelist(testedValue);
            if (expectedToThrow) {
                Assertions.fail("Should throw exception for invalid value [" + testedValue + "]");
            }
        } catch (Exception ex) {
            if (!expectedToThrow) {
                Assertions.fail("Should not throw for valid value [" + testedValue + "]", ex);
            }
        }
    }

    private static Stream<Arguments> provideWhiteListValidateWithEmptyWhitelistArguments() {
        CustomWhiteListed customChars = new CustomWhiteListed() {
            @Override
            public String permitted() {
                return "%";
            }

            @Override
            public Class<? extends Annotation> annotationType() {
                return CustomWhiteListed.class;
            }
        };

        return Stream.of(
                Arguments.of("abc.", null, true),
                Arguments.of("abc%", customChars, true),
                Arguments.of("", null, true)
            );
    }

    @ParameterizedTest
    @MethodSource("provideWhiteListValidateWithEmptyWhitelistArguments")
    void whiteListValidateWithEmptyWhitelist(String testedValue, CustomWhiteListed whiteListed, boolean expectedIsValid) {

        when(domibusPropertyProvider.getProperty(FieldBlacklistValidator.WHITELIST_PROPERTY)).thenReturn("^[\\w\\-\\.: @]*$");

        fieldBlacklistValidator.initialize(null);

        ValidationResult actualValid = fieldBlacklistValidator.whiteListValidate(testedValue, whiteListed);

        Assertions.assertEquals(expectedIsValid, actualValid.isValid());
    }
}
