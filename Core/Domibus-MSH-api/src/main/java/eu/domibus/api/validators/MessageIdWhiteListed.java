package eu.domibus.api.validators;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/**
 * Annotation marking a value as an AS4 message identifier rather than user input.
 * <p>
 * The decorated parameter or field is excluded from the user input blacklist/whitelist validation
 * (domibus.userInput.blackList and domibus.userInput.whiteList) and is validated instead against
 * domibus.sendMessage.messageIdPattern, which is the property that defines what a legal message
 * identifier is.
 * <p>
 * A message identifier is chosen by the remote access point and has already been accepted by the MSH
 * by the time the Admin Console reads it back, so validating it against the characters a user is
 * allowed to type would make an already stored message unreachable. See EDELIVERY-17203.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@Target({FIELD, PARAMETER})
@Retention(RUNTIME)
public @interface MessageIdWhiteListed {
}
