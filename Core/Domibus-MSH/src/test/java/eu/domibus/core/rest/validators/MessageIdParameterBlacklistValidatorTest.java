package eu.domibus.core.rest.validators;

import eu.domibus.api.validators.CustomWhiteListed;
import eu.domibus.web.rest.ro.MessageLogFilterRequestRO;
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
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers EDELIVERY-17203: a query parameter marked as a message id must be validated against the
 * message id pattern and not against the user input whitelist.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageIdParameterBlacklistValidatorTest {

    @InjectMocks
    ObjectPropertiesMapBlacklistValidator blacklistValidator;

    @Mock
    ItemsBlacklistValidator listValidator;

    @Mock
    MessageIdParameterValidator messageIdParameterValidator;

    @Test
    public void messageIdParameterBypassesTheWhitelistAndPassesThePattern() {
        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("messageId", new String[]{"test~17203@domibus.eu"});
        when(messageIdParameterValidator.isValid("test~17203@domibus.eu")).thenReturn(true);

        ObjectPropertiesMapBlacklistValidator.Parameter payload = new ObjectPropertiesMapBlacklistValidator.Parameter(
                queryParams, null, null, Set.of("messageId"));

        Assertions.assertTrue(blacklistValidator.validateWithEmptyWhitelist(payload, (CustomWhiteListed) null).isValid());
        // the whitelist must not be consulted for a message id
        verify(listValidator, never()).validateWithEmptyWhitelist(any(String[].class), any());
    }

    @Test
    public void messageIdParameterIsStillRejectedWhenItBreaksThePattern() {
        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("messageId", new String[]{"test£17203@domibus.eu"});
        when(messageIdParameterValidator.isValid("test£17203@domibus.eu")).thenReturn(false);
        when(messageIdParameterValidator.getErrorMessage("messageId")).thenReturn("Invalid message id in [messageId]");

        ObjectPropertiesMapBlacklistValidator.Parameter payload = new ObjectPropertiesMapBlacklistValidator.Parameter(
                queryParams, null, null, Set.of("messageId"));

        Assertions.assertTrue(blacklistValidator.validateWithEmptyWhitelist(payload, (CustomWhiteListed) null).isInvalid());
        Assertions.assertEquals("Invalid message id in [messageId]", blacklistValidator.getErrorMessage());
    }

    @Test
    public void theOtherParametersOfTheSameRequestAreStillWhitelistValidated() {
        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("messageId", new String[]{"test~17203@domibus.eu"});
        queryParams.put("mshRole", new String[]{"RECEIVING;="});
        when(messageIdParameterValidator.isValid("test~17203@domibus.eu")).thenReturn(true);
        when(listValidator.validateWithEmptyWhitelist(any(String[].class), isNull()))
                .thenReturn(ValidationResult.invalid(Collections.emptyList()));

        ObjectPropertiesMapBlacklistValidator.Parameter payload = new ObjectPropertiesMapBlacklistValidator.Parameter(
                queryParams, null, null, Set.of("messageId"));

        // exempting messageId must not exempt the rest of the request
        Assertions.assertTrue(blacklistValidator.validateWithEmptyWhitelist(payload, (CustomWhiteListed) null).isInvalid());
    }

    @Test
    public void anUnannotatedParameterKeepsTheWhitelistBehaviour() {
        Map<String, String[]> queryParams = new HashMap<>();
        queryParams.put("messageId", new String[]{"test~17203@domibus.eu"});
        when(listValidator.validateWithEmptyWhitelist(any(String[].class), isNull()))
                .thenReturn(ValidationResult.invalid(Collections.emptyList()));

        ObjectPropertiesMapBlacklistValidator.Parameter payload = new ObjectPropertiesMapBlacklistValidator.Parameter(
                queryParams, MessageLogFilterRequestRO.class, null);

        Assertions.assertTrue(blacklistValidator.validateWithEmptyWhitelist(payload, (CustomWhiteListed) null).isInvalid());
        verify(messageIdParameterValidator, never()).isValid(org.mockito.ArgumentMatchers.anyString());
    }
}
