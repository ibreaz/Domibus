package eu.domibus.core.payload.persistence;

import eu.domibus.api.model.PartInfo;
import eu.domibus.core.property.PropertyUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class PayloadStorageExceptionMapper {

    private static final Pattern MYSQL_PACKET_LIMIT_PATTERN = Pattern.compile("packet for query is too large \\(([\\d,]+)\\s*>\\s*([\\d,]+)\\)", Pattern.CASE_INSENSITIVE);

    public RuntimeException map(PartInfo partInfo, RuntimeException exception) {
        InvalidPayloadSizeException invalidPayloadSizeException = toInvalidPayloadSizeException(partInfo, exception);
        return invalidPayloadSizeException != null ? invalidPayloadSizeException : exception;
    }

    private InvalidPayloadSizeException toInvalidPayloadSizeException(PartInfo partInfo, RuntimeException exception) {
        Set<Throwable> visited = new HashSet<>();
        Throwable current = exception;
        while (current != null && visited.add(current)) {
            String message = current.getMessage();
            if (StringUtils.isNotBlank(message)) {
                java.util.regex.Matcher matcher = MYSQL_PACKET_LIMIT_PATTERN.matcher(message);
                if (matcher.find()) {
                    Long actualBytes = resolveActualBytes(partInfo, matcher.group(1));
                    Long limitBytes = PropertyUtils.parseLongOrNull(matcher.group(2));
                    if (actualBytes != null && limitBytes != null) {
                        return new InvalidPayloadSizeException(buildTechnicalLimitMessage(partInfo, actualBytes, limitBytes));
                    }
                    return new InvalidPayloadSizeException(buildTechnicalLimitFallbackMessage(partInfo));
                }
            }
            current = current.getCause();
        }
        return null;
    }

    private Long resolveActualBytes(PartInfo partInfo, String actualBytesFromException) {
        if (partInfo != null && partInfo.getLength() > 0) {
            return partInfo.getLength();
        }
        return PropertyUtils.parseLongOrNull(actualBytesFromException);
    }

    private String buildTechnicalLimitMessage(PartInfo partInfo, long actualBytes, long limitBytes) {
        String baseMessage = "Payload size [" + toDisplayedKilobytes(actualBytes) + " kb] is greater than the maximum technical limit ["
                + toDisplayedKilobytes(limitBytes) + " kb]";
        if (partInfo == null || StringUtils.isBlank(partInfo.getHref())) {
            return baseMessage;
        }
        return baseMessage + " for payload [" + partInfo.getHref() + "]";
    }

    private String buildTechnicalLimitFallbackMessage(PartInfo partInfo) {
        if (partInfo == null || StringUtils.isBlank(partInfo.getHref())) {
            return "Payload size is greater than the maximum technical limit";
        }
        return "Payload size is greater than the maximum technical limit for payload [" + partInfo.getHref() + "]";
    }

    private long toDisplayedKilobytes(long bytes) {
        return (long) Math.ceil(bytes / 1024d);
    }
}