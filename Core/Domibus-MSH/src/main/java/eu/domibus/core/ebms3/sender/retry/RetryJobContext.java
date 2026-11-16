package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.model.AgreementRefEntity;
import eu.domibus.api.model.From;
import eu.domibus.api.model.ServiceEntity;
import eu.domibus.api.model.To;
import eu.domibus.api.model.UserMessage;
import eu.domibus.common.model.configuration.LegConfiguration;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-thread holder for a retry-batch {@link LegConfiguration} cache shared across
 * {@link SendRetryWorker}'s coordinator and helper threads.
 */
final class RetryJobContext {

    private static final ThreadLocal<RetryLegCache> LEG_CACHE = new ThreadLocal<>();

    private RetryJobContext() {
    }

    static final class RetryLegCache extends ConcurrentHashMap<MessageRoutingKey, LegConfiguration> {
        private static final long serialVersionUID = 1L;

        @Override
        public LegConfiguration get(Object key) {
            if (!(key instanceof MessageRoutingKey)) {
                return null;
            }
            return super.get(key);
        }
    }

    static RetryLegCache newSharedCache() {
        return new RetryLegCache();
    }

    static void set(RetryLegCache cache) {
        if (cache == null) {
            LEG_CACHE.remove();
        } else {
            LEG_CACHE.set(cache);
        }
    }

    static RetryLegCache get() {
        return LEG_CACHE.get();
    }

    static void clear() {
        LEG_CACHE.remove();
    }

    static final class MessageRoutingKey {
        private final String[] parts;
        private final int hashCode;

        private MessageRoutingKey(String... parts) {
            this.parts = parts;
            this.hashCode = Arrays.hashCode(parts);
        }

        /**
         * Returns null when mandatory routing metadata is missing (e.g. To PartyId before Dynamic Discovery),
         * so the caller falls back to full per-message PMode resolution.
         */
        static MessageRoutingKey from(UserMessage userMessage) {
            if (userMessage == null || userMessage.getPartyInfo() == null) {
                return null;
            }
            From from = userMessage.getPartyInfo().getFrom();
            To to = userMessage.getPartyInfo().getTo();
            if (from == null || to == null || from.getFromPartyId() == null || to.getToPartyId() == null
                    || StringUtils.isBlank(from.getFromPartyId().getValue())
                    || StringUtils.isBlank(to.getToPartyId().getValue())
                    || StringUtils.isBlank(from.getRoleValue())
                    || StringUtils.isBlank(to.getRoleValue())) {
                return null;
            }
            ServiceEntity service = userMessage.getService();
            if (service == null || StringUtils.isBlank(service.getValue()) || StringUtils.isBlank(userMessage.getActionValue())) {
                return null;
            }
            AgreementRefEntity agreement = userMessage.getAgreementRef();
            boolean hasAgreement = agreement != null && StringUtils.isNotEmpty(agreement.getValue());

            return new MessageRoutingKey(
                    normalize(from.getFromPartyId().getValue()),
                    normalize(from.getFromPartyId().getType()),
                    normalize(from.getRoleValue()),
                    normalize(to.getToPartyId().getValue()),
                    normalize(to.getToPartyId().getType()),
                    normalize(to.getRoleValue()),
                    normalize(service.getValue()),
                    normalize(service.getType()),
                    normalize(userMessage.getActionValue()),
                    hasAgreement ? normalize(agreement.getValue()) : "",
                    hasAgreement ? normalize(agreement.getType()) : "",
                    normalize(userMessage.getMpcValue())
            );
        }

        private static String normalize(String value) {
            return value == null ? "" : value.toLowerCase(Locale.ROOT);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof MessageRoutingKey)) return false;
            MessageRoutingKey that = (MessageRoutingKey) o;
            return hashCode == that.hashCode && Arrays.equals(parts, that.parts);
        }

        @Override
        public int hashCode() {
            return hashCode;
        }
    }
}
