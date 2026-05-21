package eu.domibus.core.payload;

import eu.domibus.core.payload.persistence.InvalidPayloadSizeException;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

@Service
/**
 * Converts payload-processing failures into business-safe error details.
 *
 * <p>This helper is used by payload storage and download failure paths to preserve
 * explicit payload-size validation messages, normalize wrapped exceptions, and avoid
 * leaking low-level persistence details directly to plugin-facing error responses.</p>
 */
public class PayloadFailureMessageSanitizer {

    /**
     * Fallback message returned when no meaningful failure detail can be extracted.
     */
    private static final String GENERIC_FAILURE_MESSAGE = "Attachment content processing failed";

    /**
     * Generic business-safe message used when the payload exceeds the active storage limit
     * but an exact size/limit pair cannot be resolved from the exception chain.
     */
    private static final Pattern DOMIBUS_CODE_PREFIX = Pattern.compile("^(\\[[A-Z_]+_\\d+]:\\s*)+");

    /**
     * Prefix added by storage wrappers before the underlying technical failure message.
     */
    private static final String STORE_PAYLOAD_PREFIX = "Failed to store payload content:";

    public String toBusinessMessage(Throwable throwable) {
        InvalidPayloadSizeException invalidPayloadSizeException = ExceptionUtils.getThrowableList(throwable).stream()
                .filter(InvalidPayloadSizeException.class::isInstance)
                .map(InvalidPayloadSizeException.class::cast)
                .findFirst()
                .orElse(null);
        if (invalidPayloadSizeException != null) {
            return sanitizeMessage(invalidPayloadSizeException.getMessage());
        }

        String message = firstNonBlankMessage(throwable);
        return sanitizeMessage(message);
    }

    private String firstNonBlankMessage(Throwable throwable) {
        Set<Throwable> visited = new HashSet<>();
        Throwable current = throwable;
        while (current != null && visited.add(current)) {
            if (StringUtils.isNotBlank(current.getMessage())) {
                return current.getMessage();
            }
            current = current.getCause();
        }
        return null;
    }

    private String sanitizeMessage(String message) {
        if (StringUtils.isBlank(message)) {
            return GENERIC_FAILURE_MESSAGE;
        }

        String sanitized = DOMIBUS_CODE_PREFIX.matcher(message).replaceFirst("").trim();
        if (sanitized.startsWith(STORE_PAYLOAD_PREFIX)) {
            sanitized = StringUtils.removeStart(sanitized, STORE_PAYLOAD_PREFIX).trim();
            sanitized = DOMIBUS_CODE_PREFIX.matcher(sanitized).replaceFirst("").trim();
        }

        return StringUtils.defaultIfBlank(sanitized, GENERIC_FAILURE_MESSAGE);
    }
}