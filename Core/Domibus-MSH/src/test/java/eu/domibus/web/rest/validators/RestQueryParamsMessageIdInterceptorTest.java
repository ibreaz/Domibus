package eu.domibus.web.rest.validators;

import eu.domibus.api.validators.MessageIdWhiteListed;
import eu.domibus.web.rest.MessageResource;
import eu.domibus.web.rest.ro.ErrorLogFilterRequestRO;
import eu.domibus.web.rest.ro.LatestIncomingMessageRequestRO;
import eu.domibus.web.rest.ro.MessageLogFilterRequestRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.annotation.RequestParam;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Covers EDELIVERY-17203: the message id annotation must be resolved on methods that take more than
 * one request parameter, which is where the download endpoints sit.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RestQueryParamsMessageIdInterceptorTest {

    @InjectMocks
    RestQueryParamsValidationInterceptor interceptor;

    @SuppressWarnings("unused")
    static class TestResource {
        public void twoParameters(@MessageIdWhiteListed @RequestParam(value = "messageId") String messageId,
                                  @RequestParam(value = "mshRole") String mshRole) {
        }

        public void namedAttribute(@MessageIdWhiteListed @RequestParam(name = "refToMessageId") String refToMessageId) {
        }

        public void notAnnotated(@RequestParam(value = "messageId") String messageId) {
        }
    }

    private List<MethodParameter> parametersOf(Class<?> clazz, String methodName) {
        Method method = Arrays.stream(clazz.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        return IntStream.range(0, method.getParameterCount())
                .mapToObj(i -> new MethodParameter(method, i))
                .collect(Collectors.toList());
    }

    @Test
    public void resolvesTheAnnotationOnAMethodWithSeveralParameters() {
        Set<String> result = interceptor.extractMessageIdParameters(parametersOf(TestResource.class, "twoParameters"), null);

        Assertions.assertEquals(Set.of("messageId"), result);
    }

    @Test
    public void readsTheNameFromTheRequestParamNameAttribute() {
        Set<String> result = interceptor.extractMessageIdParameters(parametersOf(TestResource.class, "namedAttribute"), null);

        Assertions.assertEquals(Set.of("refToMessageId"), result);
    }

    @Test
    public void anUnannotatedParameterIsNotCollected() {
        Set<String> result = interceptor.extractMessageIdParameters(parametersOf(TestResource.class, "notAnnotated"), null);

        Assertions.assertTrue(result.isEmpty());
    }

    @Test
    public void collectsTheAnnotatedFieldsOfAFilterRequestObject() {
        Set<String> result = interceptor.extractMessageIdParameters(List.of(), MessageLogFilterRequestRO.class);

        Assertions.assertEquals(Set.of("messageId", "refToMessageId"), result);
        // conversationId is deliberately left on the user input whitelist for now
        Assertions.assertFalse(result.contains("conversationId"));
    }

    @Test
    public void collectsTheMessageIdFieldsOfTheErrorLogFilter() {
        Set<String> result = interceptor.extractMessageIdParameters(List.of(), ErrorLogFilterRequestRO.class);

        Assertions.assertEquals(Set.of("errorSignalMessageId", "messageInErrorId"), result);
    }

    @Test
    public void collectsTheTestMessageIdOfTheConnectionMonitoringFilter() {
        Set<String> result = interceptor.extractMessageIdParameters(List.of(), LatestIncomingMessageRequestRO.class);

        Assertions.assertEquals(Set.of("userMessageId"), result);
        // partyId and senderPartyId are user input and stay on the whitelist
        Assertions.assertFalse(result.contains("partyId"));
    }

    @Test
    public void theDownloadEndpointsAreAnnotated() {
        List.of("downloadUserMessage", "checkCanDownload", "downloadEnvelopes", "resend").forEach(methodName -> {
            Set<String> result = interceptor.extractMessageIdParameters(parametersOf(MessageResource.class, methodName), null);
            Assertions.assertTrue(result.contains("messageId"),
                    "MessageResource." + methodName + " must exempt messageId from the user input whitelist");
        });
    }
}
