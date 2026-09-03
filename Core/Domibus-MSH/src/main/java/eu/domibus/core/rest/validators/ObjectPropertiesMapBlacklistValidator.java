package eu.domibus.core.rest.validators;

import eu.domibus.api.validators.CustomWhiteListed;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.web.rest.validators.ObjectWhiteListed;
import org.apache.commons.text.StringEscapeUtils;
import org.slf4j.Logger;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * Custom validator that checks that all Strings in the map do not contain any char from the blacklist
 * Uses the custom annotation if it is declared on the fields of the type class
 *
 * {@link StringEscapeUtils#escapeHtml4} is needed to avoid reflecting XSS injection back to a backend client
 *
 * @author Ion Perpegel
 * @since 4.2
 */
@Component
public class ObjectPropertiesMapBlacklistValidator extends BaseBlacklistValidator<ObjectWhiteListed, ObjectPropertiesMapBlacklistValidator.Parameter> {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(ObjectPropertiesMapBlacklistValidator.class);

    private static ThreadLocal<String> messageHolder = ThreadLocal.withInitial(() -> ObjectWhiteListed.MESSAGE);

    private ItemsBlacklistValidator listValidator;

    private MessageIdParameterValidator messageIdParameterValidator;

    public ObjectPropertiesMapBlacklistValidator(ItemsBlacklistValidator listValidator,
                                                 MessageIdParameterValidator messageIdParameterValidator) {
        this.listValidator = listValidator;
        this.messageIdParameterValidator = messageIdParameterValidator;
    }

    @Override
    public void init() {
        super.init();
        listValidator.init();
    }

    @Override
    public String getErrorMessage() {
        return messageHolder.get();
    }

    @Override
    public ValidationResult validateWithEmptyWhitelist(Parameter value, CustomWhiteListed customAnnotation) {
        Map<String, String[]> valuesMap = value.getValues();
        if (valuesMap == null || valuesMap.isEmpty()) {
            LOG.trace("Parameters map is empty, exiting");
            return ValidationResult.valid();
        }

        for (Map.Entry<String, String[]> pair : valuesMap.entrySet()) {
            if (value.isMessageIdParameter(pair.getKey())) {
                // not user input: validated against the message id pattern instead of the whitelist
                ValidationResult messageIdResult = validateMessageIdParameter(pair.getKey(), pair.getValue());
                if (messageIdResult.isInvalid()) {
                    return messageIdResult;
                }
                continue;
            }

            CustomWhiteListed whitelistAnnotation = null;
            Class parameterType = value.getParameterType();
            if (parameterType != null) {
                // use custom whitelist chars, if declared on the parameter or corresponding field
                whitelistAnnotation = value.getParameterAnnotation();
                String prop = pair.getKey();
                try {
                    Field field = parameterType.getDeclaredField(prop);
                    CustomWhiteListed fieldWhitelistAnnotation = field.getAnnotation(CustomWhiteListed.class);
                    if (fieldWhitelistAnnotation != null) {
                        // field annotation takes precedence
                        whitelistAnnotation = fieldWhitelistAnnotation;
                    }
                } catch (NoSuchFieldException e) {
                    LOG.trace("Could not find property named [{}] in metadata class", prop);
                }
            }

            String[] val = pair.getValue();
            ValidationResult validationResult = listValidator.validateWithEmptyWhitelist(val, whitelistAnnotation);
            if (validationResult.isInvalid()) {
                messageHolder.set("Forbidden character(s) detected in the parameter ["
                        + pair.getKey() + "]: "
                        + validationResult.getForbiddenCharacters());
                LOG.debug(messageHolder.get());
                return validationResult;
            }
        }

        LOG.trace("Successfully validated values: [{}]", valuesMap);
        return ValidationResult.valid();
    }

    protected ValidationResult validateMessageIdParameter(String parameterName, String[] values) {
        if (values == null) {
            return ValidationResult.valid();
        }
        for (String messageId : values) {
            if (!messageIdParameterValidator.isValid(messageId)) {
                messageHolder.set(messageIdParameterValidator.getErrorMessage(parameterName));
                LOG.debug(messageHolder.get());
                // the offending characters are not reported: the constraint is a pattern, not a character set
                return ValidationResult.invalid(Collections.emptyList());
            }
        }
        return ValidationResult.valid();
    }

    public static class Parameter {
        private Map<String, String[]> values;
        private Class parameterType;
        private CustomWhiteListed parameterAnnotation;
        // names of the query parameters annotated with MessageIdWhiteListed
        private Set<String> messageIdParameters = Collections.emptySet();

        public Set<String> getMessageIdParameters() {
            return messageIdParameters;
        }

        public void setMessageIdParameters(Set<String> messageIdParameters) {
            this.messageIdParameters = messageIdParameters == null ? Collections.emptySet() : messageIdParameters;
        }

        public boolean isMessageIdParameter(String parameterName) {
            return messageIdParameters.contains(parameterName);
        }

        public Class getParameterType() {
            return parameterType;
        }

        public void setParameterType(Class parameterType) {
            this.parameterType = parameterType;
        }

        public CustomWhiteListed getParameterAnnotation() {
            return parameterAnnotation;
        }

        public void setParameterAnnotation(CustomWhiteListed parameterAnnotation) {
            this.parameterAnnotation = parameterAnnotation;
        }

        public Map<String, String[]> getValues() {
            return values;
        }

        public void setValues(Map<String, String[]> values) {
            this.values = values;
        }

        public Parameter(Map<String, String[]> values, Class parameterType, CustomWhiteListed parameterAnnotation) {
            this(values, parameterType, parameterAnnotation, Collections.emptySet());
        }

        public Parameter(Map<String, String[]> values, Class parameterType, CustomWhiteListed parameterAnnotation,
                         Set<String> messageIdParameters) {
            this.values = values;
            this.parameterType = parameterType;
            this.parameterAnnotation = parameterAnnotation;
            setMessageIdParameters(messageIdParameters);
        }
    }
}
