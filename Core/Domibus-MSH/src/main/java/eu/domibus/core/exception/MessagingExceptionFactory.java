
package eu.domibus.core.exception;

import eu.domibus.api.pmode.PModeException;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.messaging.DuplicateMessageException;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.messaging.PModeMismatchException;
import eu.domibus.messaging.PModeMissingException;
import eu.domibus.plugin.exception.TransformationException;
import org.springframework.dao.DataIntegrityViolationException;


/**
 * TODO: add class description
 */
public class MessagingExceptionFactory {

    /**
     * Message thrown by {@link eu.domibus.core.pmode.provider.CachingPModeProvider} when a pMode configuration
     * row exists but could not be read. Shared with that class so {@link #transform(Exception, ErrorCode)} can
     * recognize the "pMode not loaded" case by exact match rather than by exception type alone (the same
     * {@link ConfigurationException} type is also thrown by unrelated pMode matching problems).
     */
    public static final String PMODE_NOT_LOADED_MESSAGE = "Could not load the pMode. Please ensure there is a pMode uploaded.";

    public static MessagingProcessingException transform(EbMS3Exception originalException) {


        ErrorCode errorCode = originalException.getErrorCodeObject();
        MessagingProcessingException messagingProcessingException;

        String message = ErrorCode.EbMS3ErrorCode.findErrorCodeBy(originalException.getErrorCodeObject().getErrorCodeName()).getShortDescription() + " detail: " + originalException.getErrorDetail();

        switch (errorCode) {
            case EBMS_0007:
                messagingProcessingException = new TransformationException(message, originalException);
                break;
            case EBMS_0001:
            case EBMS_0003:
            case EBMS_0004:
                messagingProcessingException = new PModeMismatchException(message, originalException);
                break;
            case EBMS_0010:
                if (originalException.getCause() instanceof IllegalStateException
                        || originalException.getCause() instanceof PModeMissingException) {
                    // Thrown by PModeProvider#findProcessingType/#findUserMessageExchangeContext when
                    // CachingPModeProvider#init() finds no pMode configuration row at all. The cause is
                    // the raw IllegalStateException when findProcessingType/findUserMessageExchangeContext
                    // itself builds the EbMS3Exception, or an already-typed PModeMissingException when
                    // DynamicDiscoveryPModeProvider re-wraps it on the way out.
                    messagingProcessingException = new PModeMissingException(message, originalException);
                } else {
                    messagingProcessingException = new PModeMismatchException(message, originalException);
                }
                break;
            default:
                if (originalException.getCause() instanceof DataIntegrityViolationException &&
                    originalException.getCause().getMessage() != null &&
                    originalException.getCause().getMessage().contains("UK_USER_MSG_MESSAGE_ID")) {
                    messagingProcessingException = new DuplicateMessageException(message, originalException);
                } else {
                    messagingProcessingException = new MessagingProcessingException(message, originalException);
                }
        }

        messagingProcessingException.setEbms3ErrorCode(errorCode);
        return messagingProcessingException;
    }

    public static MessagingProcessingException transform(Exception originalException, ErrorCode errorCode) {
        MessagingProcessingException messagingProcessingException;
        if (originalException instanceof ConfigurationException
                && PMODE_NOT_LOADED_MESSAGE.equals(originalException.getMessage())) {
            // CachingPModeProvider#load(): a pMode configuration row exists but could not be read.
            messagingProcessingException = new PModeMissingException(originalException.getMessage(), originalException);
        } else if (originalException instanceof PModeException || originalException instanceof ConfigurationException) {
            // The submitted message does not match any configured process (leg/security-profile/party
            // matching, dynamic discovery lookup, ...): a pMode configuration problem from the caller's
            // perspective, so plugins can catch a single, specific exception type instead of
            // pattern-matching messages.
            messagingProcessingException = new PModeMismatchException(originalException.getMessage(), originalException);
        } else {
            messagingProcessingException = new MessagingProcessingException(originalException.getMessage(), originalException);
        }
        messagingProcessingException.setEbms3ErrorCode(errorCode);
        return messagingProcessingException;
    }

}
