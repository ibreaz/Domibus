package eu.domibus.core.payload;

import eu.domibus.api.model.PartInfo;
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
/**
 * Converts payload-processing failures into business-safe error details.
 *
 * <p>This helper is used by payload storage and download failure paths to preserve
 * explicit payload-size validation messages, normalize wrapped exceptions, and avoid
 * leaking low-level persistence details directly to plugin-facing error responses.</p>
 */
public class PayloadFailureMessageSanitizer {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PayloadFailureMessageSanitizer.class);

    /**
     * Fallback message returned when no meaningful failure detail can be extracted.
     */
    private static final String GENERIC_FAILURE_MESSAGE = "Attachment content processing failed";

    /**
     * Generic business-safe message used when the payload exceeds the active storage limit
     * but an exact size/limit pair cannot be resolved from the exception chain.
     */
    private static final String OVERSIZED_STORAGE_FAILURE_MESSAGE = "Attachment content is too large for the configured payload storage limit";

    /**
     * Removes Domibus error-code prefixes such as [DOM_007]: from exception messages.
     */
    private static final Pattern DOMIBUS_CODE_PREFIX = Pattern.compile("^(\\[[A-Z_]+_\\d+]:\\s*)+");

    /**
     * Extracts the actual and allowed byte counts from MySQL packet-limit failures.
     */
    private static final Pattern MYSQL_PACKET_LIMIT_PATTERN = Pattern.compile("packet for query is too large \\(([\\d,]+)\\s*>\\s*([\\d,]+)\\)", Pattern.CASE_INSENSITIVE);

    /**
     * Prefix added by storage wrappers before the underlying technical failure message.
     */
    private static final String STORE_PAYLOAD_PREFIX = "Failed to store payload content:";

    public String toBusinessMessage(Throwable throwable) {
        return toBusinessMessage(throwable, null);
    }

    public String toBusinessMessage(Throwable throwable, PartInfo partInfo) {
        String explicitPayloadSizeMessage = sanitizeExplicitPayloadSizeMessage(firstNonBlankMessage(throwable));
        if (explicitPayloadSizeMessage != null) {
            return explicitPayloadSizeMessage;
        }

        String oversizedStorageMessage = toOversizedPayloadStorageMessage(throwable, partInfo);
        if (oversizedStorageMessage != null) {
            return oversizedStorageMessage;
        }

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

    private String sanitizeExplicitPayloadSizeMessage(String message) {
        if (!isExplicitPayloadSizeMessage(message)) {
            return null;
        }
        return sanitizeMessage(message);
    }

    private boolean isExplicitPayloadSizeMessage(String message) {
        return StringUtils.isNotBlank(message)
                && message.contains("Payload size [")
                && message.contains("greater than the maximum value defined");
    }

    private String toOversizedPayloadStorageMessage(Throwable throwable, PartInfo partInfo) {
        StorageLimitDetails details = extractStorageLimitDetails(throwable);
        if (details == null) {
            return null;
        }

        Long actualSize = resolveActualSize(partInfo, details.actualBytes);
        if (actualSize == null || details.limitBytes == null) {
            return OVERSIZED_STORAGE_FAILURE_MESSAGE;
        }

        String payloadHref = partInfo != null ? partInfo.getHref() : null;
        if (StringUtils.isBlank(payloadHref)) {
            return "Payload size [" + actualSize + " b] is greater than the maximum value defined [" + details.limitBytes + " b]";
        }

        return "Payload size [" + actualSize + " b] is greater than the maximum value defined [" + details.limitBytes + " b] for payload [" + payloadHref + "]";
    }

    private Long resolveActualSize(PartInfo partInfo, Long actualBytes) {
        if (partInfo != null && partInfo.getLength() >= 0) {
            return partInfo.getLength();
        }
        return actualBytes;
    }

    private StorageLimitDetails extractStorageLimitDetails(Throwable throwable) {
        Set<Throwable> visited = new HashSet<>();
        Throwable current = throwable;
        while (current != null && visited.add(current)) {
            StorageLimitDetails details = extractStorageLimitDetails(current.getMessage());
            if (details != null) {
                return details;
            }
            current = current.getCause();
        }
        return null;
    }

    private StorageLimitDetails extractStorageLimitDetails(String message) {
        if (StringUtils.isBlank(message)) {
            return null;
        }

        java.util.regex.Matcher matcher = MYSQL_PACKET_LIMIT_PATTERN.matcher(message);
        if (!matcher.find()) {
            return null;
        }

        Long actualBytes = parseLong(matcher.group(1));
        Long limitBytes = parseLong(matcher.group(2));
        if (actualBytes == null || limitBytes == null) {
            return null;
        }
        return new StorageLimitDetails(actualBytes, limitBytes);
    }

    private Long parseLong(String numericValue) {
        if (StringUtils.isBlank(numericValue)) {
            return null;
        }

        try {
            return Long.parseLong(numericValue.replace(",", ""));
        } catch (NumberFormatException e) {
            LOG.debug("Could not parse numeric storage limit value [{}]", numericValue, e);
            return null;
        }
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

    private static class StorageLimitDetails {
        private final Long actualBytes;
        private final Long limitBytes;

        private StorageLimitDetails(Long actualBytes, Long limitBytes) {
            this.actualBytes = actualBytes;
            this.limitBytes = limitBytes;
        }
    }
}