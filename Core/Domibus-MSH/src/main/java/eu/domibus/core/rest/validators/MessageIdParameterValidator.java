package eu.domibus.core.rest.validators;

import eu.domibus.api.util.DomibusStringUtil;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.springframework.stereotype.Component;

/**
 * Validates values marked with {@link eu.domibus.api.validators.MessageIdWhiteListed} against
 * domibus.sendMessage.messageIdPattern instead of the user input whitelist/blacklist.
 * <p>
 * This is the same rule the /ext REST API applies through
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
     * @param value the message identifier to validate
     * @return true when the value conforms to domibus.sendMessage.messageIdPattern. A blank value is
     * valid: it carries no identifier to check, which is the case for an unused search filter.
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
     * Builds the error message for an invalid message identifier.
     * <p>
     * The offending value is deliberately left out: the message travels back to the caller and the
     * value is request controlled, so echoing it would reflect unvalidated input.
     *
     * @param location the parameter or property name the value was read from
     */
    public String getErrorMessage(String location) {
        return "Invalid message id in [" + location + "]: it does not conform to "
                + DomibusStringUtil.MESSAGE_ID_PATTERN;
    }
}
