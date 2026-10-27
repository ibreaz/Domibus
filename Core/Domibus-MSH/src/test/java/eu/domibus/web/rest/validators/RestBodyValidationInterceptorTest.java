package eu.domibus.web.rest.validators;

import eu.domibus.core.rest.validators.ObjectBlacklistValidator;
import eu.domibus.web.rest.ro.MessageFilterRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.MethodParameter;

import jakarta.validation.ValidationException;
import java.lang.reflect.Type;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RestBodyValidationInterceptorTest {
    @InjectMocks
    RestBodyValidationInterceptor restBodyValidationInterceptor;

    @Mock
    ObjectBlacklistValidator blacklistValidator;

    @Test
    public void handleQueryParamsTestValid() {
        MessageFilterRO ro = new MessageFilterRO();
        ro.setPersisted(false);
        ro.setEntityId("1");
        ro.setBackendName("jms");

        Object actualBody = restBodyValidationInterceptor.handleRequestBody(ro);

        Assertions.assertEquals(ro, actualBody);
        verify(blacklistValidator).validateWithEmptyWhitelist(ro);
    }

    @Test
    public void handleSupports(@Mock MethodParameter methodParameter, @Mock Type type) {

        boolean actual = restBodyValidationInterceptor.supports(methodParameter, type, null);

        Assertions.assertEquals(true, actual);
    }
}
