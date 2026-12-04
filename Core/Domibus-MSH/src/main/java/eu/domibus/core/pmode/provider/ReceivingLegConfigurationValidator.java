package eu.domibus.core.pmode.provider;

import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Payload;
import eu.domibus.common.model.configuration.PayloadProfile;
import eu.domibus.common.model.configuration.PropertySet;
import eu.domibus.messaging.PModeMismatchException;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Checks the receiving settings of already matched legs before a party override permits choosing a representative.
 * Compares effective definitions, not PMode names or persistence identifiers. Sending settings and logging-only
 * differences do not distinguish receiving processing; security is validated separately against the receiver party.
 */
@Component
public class ReceivingLegConfigurationValidator {

    public void validateEquivalentProcessing(Collection<LegConfiguration> legs) throws PModeMismatchException {
        LegConfiguration reference = legs.iterator().next();
        for (LegConfiguration candidate : legs) {
            List<String> differences = getReceivingDifferences(reference, candidate);
            if (!differences.isEmpty()) {
                throw new PModeMismatchException(ErrorCode.EbMS3ErrorCode.EBMS_0001,
                        "Ambiguous receiving leg configurations [" + reference.getName()
                        + "," + candidate.getName() + "] with a party security profile override: different "
                        + String.join(", ", differences) + ". The overridden message profile cannot identify the sender's leg.");
            }
        }
    }

    private List<String> getReceivingDifferences(LegConfiguration first, LegConfiguration second) {
        List<String> differences = new ArrayList<>();
        if (!Objects.equals(payloadMaxSize(first.getPayloadProfile()), payloadMaxSize(second.getPayloadProfile()))
                || !CollectionUtils.isEqualCollection(payloadDefinitions(first.getPayloadProfile()), payloadDefinitions(second.getPayloadProfile()))) {
            differences.add("payloadProfile");
        }
        if (!CollectionUtils.isEqualCollection(propertyDefinitions(first.getPropertySet()), propertyDefinitions(second.getPropertySet()))) {
            differences.add("propertySet");
        }
        if (first.getReliability().getReplyPattern() != second.getReliability().getReplyPattern()
                || first.getReliability().isNonRepudiation() != second.getReliability().isNonRepudiation()) {
            differences.add("reliability");
        }
        if (first.getReceptionAwareness().getDuplicateDetection() != second.getReceptionAwareness().getDuplicateDetection()) {
            differences.add("receptionAwareness.duplicateDetection");
        }
        if (!Objects.equals(first.getSplitting() == null ? null : first.getSplitting().getJoinInterval(),
                second.getSplitting() == null ? null : second.getSplitting().getJoinInterval())) {
            differences.add("splitting");
        }
        if (first.getErrorHandling().isBusinessErrorNotifyConsumer() != second.getErrorHandling().isBusinessErrorNotifyConsumer()) {
            differences.add("errorHandling.businessErrorNotifyConsumer");
        }
        // Null preserves the notification service's default and is persisted as an absent override.
        if (!Objects.equals(first.isAsyncNotification(), second.isAsyncNotification())) {
            differences.add("asyncNotification");
        }
        // Incoming MPC is set by Ebms3UserMessageMapperImpl from the message or the ebMS default, not the leg.
        return differences;
    }

    private Long payloadMaxSize(PayloadProfile profile) {
        return profile == null ? null : effectiveMaxSize(profile.getMaxSize());
    }

    private List<PayloadDefinition> payloadDefinitions(PayloadProfile profile) {
        if (profile == null) {
            return List.of();
        }
        return CollectionUtils.emptyIfNull(profile.getPayloads()).stream()
                .map(payload -> new PayloadDefinition(normalizePayloadCid(payload), normalizePayloadPattern(payload.getMimeType()),
                        effectiveMaxSize(payload.getMaxSize()), payload.isRequired(), payload.isInBody()))
                .toList();
    }

    private String normalizePayloadCid(Payload payload) {
        // PayloadProfileValidator uses its regex path when either CID or MIME contains the marker.
        if (StringUtils.containsIgnoreCase(payload.getCid(), Payload.REGEX_MARKER)
                || StringUtils.containsIgnoreCase(payload.getMimeType(), Payload.REGEX_MARKER)) {
            return normalizePayloadPattern(StringUtils.defaultString(payload.getCid()).replaceAll("\\s+", ""));
        }
        return StringUtils.lowerCase(StringUtils.trimToEmpty(payload.getCid()), Locale.ROOT);
    }

    private String normalizePayloadPattern(String value) {
        // The validator also tries Pattern.matches without a regex(...) marker. Only fold case when
        // the expression has no regex metacharacters, so its literal comparison already covers it.
        return StringUtils.containsAny(value, "\\.^$|?*+()[]{}") ? value : StringUtils.lowerCase(value, Locale.ROOT);
    }

    private Long effectiveMaxSize(Long maxSize) {
        return maxSize == null || maxSize < 0 ? null : maxSize;
    }

    private List<PropertyDefinition> propertyDefinitions(PropertySet propertySet) {
        if (propertySet == null) {
            return List.of();
        }
        return CollectionUtils.emptyIfNull(propertySet.getProperties()).stream()
                .map(property -> new PropertyDefinition(StringUtils.lowerCase(property.getKey(), Locale.ROOT),
                        StringUtils.lowerCase(property.getDatatype(), Locale.ROOT), property.isRequired()))
                .toList();
    }

    private record PayloadDefinition(String cid, String mimeType, Long maxSize, boolean required, boolean inBody) {
    }

    private record PropertyDefinition(String key, String datatype, boolean required) {
    }
}
