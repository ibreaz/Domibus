package eu.domibus.core.rest.validators;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.validators.CustomWhiteListed;
import eu.domibus.web.rest.ro.JmsFilterRequestRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ObjectPropertiesMapFieldBlacklistValidatorTest {
    @InjectMocks
    ObjectPropertiesMapBlacklistValidator blacklistValidator;

    @Mock
    ItemsBlacklistValidator listValidator;

    @Mock
    MessageIdParameterValidator messageIdParameterValidator;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void handleTestValid_NoClassInfo() {
        String[] arr1 = new String[]{"", "valid value",};
        String[] arr2 = new String[]{"", "valid.value2",};

        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("param1", arr1);
        queryParams.put("param2", arr2);
        when(listValidator.validateWithEmptyWhitelist(any(String[].class), isNull())).thenReturn(ValidationResult.valid());

        ObjectPropertiesMapBlacklistValidator.Parameter payload = new ObjectPropertiesMapBlacklistValidator.Parameter(queryParams, null, null);
        ValidationResult actualValid = blacklistValidator.validateWithEmptyWhitelist(payload, (CustomWhiteListed) null);

        Assertions.assertTrue(actualValid.isValid());
    }

    @Test
    public void handleTestValid_ClassInfo() {
        String[] arr1 = new String[]{"", "valid value",};
        String[] arr2 = new String[]{"", "valid.value",};

        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("param1", arr1);
        queryParams.put("param2", arr2);
        when(listValidator.validateWithEmptyWhitelist(any(String[].class), isNull())).thenReturn(ValidationResult.valid());

        ObjectPropertiesMapBlacklistValidator.Parameter payload =
                new ObjectPropertiesMapBlacklistValidator.Parameter(queryParams, JmsFilterRequestRO.class, null);
        ValidationResult actualValid = blacklistValidator.validateWithEmptyWhitelist(payload, (CustomWhiteListed) null);

        Assertions.assertTrue(actualValid.isValid());
    }

    @Test
    public void handleTestInvalid_ClassInfo() {
        String[] arr1 = new String[]{"", "valid value",};
        String[] arr2 = new String[]{"", "invalid.value;=",};

        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("param1", arr1);
        queryParams.put("param2", arr2);
        when(listValidator.validateWithEmptyWhitelist(any(String[].class), isNull())).thenReturn(ValidationResult.invalid(Collections.emptyList()));

        ObjectPropertiesMapBlacklistValidator.Parameter payload =
                new ObjectPropertiesMapBlacklistValidator.Parameter(queryParams, JmsFilterRequestRO.class, null);
        ValidationResult actualValid = blacklistValidator.validateWithEmptyWhitelist(payload, (CustomWhiteListed) null);

        Assertions.assertFalse(actualValid.isValid());
    }
}
