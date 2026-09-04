package eu.domibus.core.rest.validators;

import eu.domibus.api.util.DomibusStringUtil;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.springframework.stereotype.Component;

/**
 * Validates values marked with {@link eu.domibus.api.validators.MessageIdWhiteListed} against
 * domibus.sendMessage.messageIdPattern. Same rule the /ext API applies through
 * eu.domibus.ext.rest.validator.MessageIdValidator, so both APIs accept the same identifiers.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@Component
public class MessageIdParameterValidator {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(MessageIdParameterValidator.class);

    protected final DomibusStringUtil domibusStringUtil;

    public MessageIdParameterValidator(DomibusStringUtil domibusStringUtil) {
        this.domibusStringUtil = domibusStringUtil;
    }

    /**
     * @return true when the value conforms to the message id pattern. Blank is valid: an unused
     * search filter carries no identifier to check.
     */
    public boolean isValid(String value) {
        if (StringUtils.isBlank(value)) {
            LOG.trace("Blank message id: nothing to validate");
            return true;
        }
        boolean valid = domibusStringUtil.isValidMessageId(value);
        LOG.trace("Validated message id against the message id pattern; valid: [{}]", valid);
        return valid;
    }

    /**
     * @param location the parameter or property name the value was read from. The value itself is
     * left out: it is request controlled and the message travels back to the caller.
     */
    public String getErrorMessage(String location) {
        return "Invalid message id in [" + location + "]: it does not conform to "
                + DomibusStringUtil.MESSAGE_ID_PATTERN;
    }
}
