package eu.domibus.core.payload;

import eu.domibus.core.payload.persistence.InvalidPayloadSizeException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class PayloadFailureMessageSanitizer {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PayloadFailureMessageSanitizer.class);

    private static final String GENERIC_FAILURE_MESSAGE = "Attachment content processing failed";
    private static final String OVERSIZED_STORAGE_FAILURE_MESSAGE = "Attachment content is too large for the configured payload storage limit";
    private static final Pattern DOMIBUS_CODE_PREFIX = Pattern.compile("^(\\[[A-Z_]+_\\d+]:\\s*)+");
    private static final String STORE_PAYLOAD_PREFIX = "Failed to store payload content:";

    public String toBusinessMessage(Throwable throwable) {
        if (containsOversizedPayloadStorageFailure(throwable)) {
            return OVERSIZED_STORAGE_FAILURE_MESSAGE;
        }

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

    private boolean containsOversizedPayloadStorageFailure(Throwable throwable) {
        Set<Throwable> visited = new HashSet<>();
        Throwable current = throwable;
        while (current != null && visited.add(current)) {
            if (isOversizedPayloadStorageMessage(current.getMessage())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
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

    private boolean isOversizedPayloadStorageMessage(String message) {
        if (StringUtils.isBlank(message)) {
            LOG.trace("Skipping oversized payload storage detection because the exception message is blank");
            return false;
        }

        String normalizedMessage = message.toLowerCase();
        return normalizedMessage.contains("packet for query is too large")
                || normalizedMessage.contains("packet too big")
                || normalizedMessage.contains("max_allowed_packet");
    }
}