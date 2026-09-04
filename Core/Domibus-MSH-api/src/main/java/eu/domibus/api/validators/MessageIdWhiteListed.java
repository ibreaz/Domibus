package eu.domibus.api.validators;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/**
 * Marks a value as an AS4 message identifier rather than user input: validated against
 * domibus.sendMessage.messageIdPattern instead of domibus.userInput.whiteList/blackList.
 * <p>
 * The identifier is chosen by the remote access point and already accepted by the MSH, so
 * restricting it to the characters a user may type would make a stored message unreachable.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@Target({FIELD, PARAMETER})
@Retention(RUNTIME)
public @interface MessageIdWhiteListed {
}
