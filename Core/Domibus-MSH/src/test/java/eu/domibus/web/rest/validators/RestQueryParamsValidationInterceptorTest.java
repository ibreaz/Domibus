package eu.domibus.web.rest.validators;

import eu.domibus.core.rest.validators.ObjectPropertiesMapBlacklistValidator;
import eu.domibus.core.rest.validators.QueryParamLengthValidator;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.validation.ValidationException;
import java.util.HashMap;
import java.util.Map;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RestQueryParamsValidationInterceptorTest {
    @InjectMocks
    RestQueryParamsValidationInterceptor restQueryParamsValidationInterceptor;

    @Mock
    ObjectPropertiesMapBlacklistValidator blacklistValidator;
    @Mock
    QueryParamLengthValidator queryParamLengthValidator;

    @Test
    public void handleQueryParamsTestValid() {
        String[] arr1 = new String[]{"", "valid value", "also invalid value"};
        String[] arr2 = new String[]{"", "valid.value-2", "also invalid value-2"};

        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("param1", arr1);
        queryParams.put("param2", arr2);

        boolean actualValid = restQueryParamsValidationInterceptor.handleQueryParams(queryParams, null);

        Assertions.assertTrue(actualValid);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void handleQueryParamsTestInValid() {
        String[] arr1 = new String[]{"", "valid value", "also valid value"};
        String[] arr2 = new String[]{"", "invalid.value;2", "also invalid value%2"};

        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("param1", arr1);
        queryParams.put("param2", arr2);
//        when(blacklistValidator.validateWithEmptyWhitelist(any(ObjectPropertiesMapBlacklistValidator.Parameter.class))).thenThrow(new ValidationException(""));

        Assertions.assertThrows(ValidationException. class, () -> restQueryParamsValidationInterceptor.handleQueryParams(queryParams, null));
    }

}
