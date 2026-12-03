package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeEventListener;
import eu.domibus.api.property.DomibusPropertyChangeListener;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PMODE_LEGCONFIGURATION_MPC_VALIDATION_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILE;

/**
 * Manages leg configuration caching for a single {@link SendRetryWorker} execution.
 *
 * <p>Retry batches often contain many messages with the same routing information.
 * Reusing their resolved {@link LegConfiguration} avoids repeated PMode matching
 * and reduces the time spent preparing messages for enqueueing.</p>
 *
 * <p>This class manages the cache lifecycle and makes the shared cache available
 * to the coordinator and helper threads through thread-local context, without
 * passing it through each retry service call.</p>
 *
 * @author Silvia Perpegel
 * @since 5.2.3
 */
@Component
public class RetryJobContext implements DomibusPropertyChangeListener, PModeEventListener {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(RetryJobContext.class);

    private final Map<String, RetryJobContext.RetryLegCache> domainCaches = new ConcurrentHashMap<>();

    private static final ThreadLocal<RetryLegCache> LEG_CACHE = new ThreadLocal<>();

    private final DomainContextProvider domainContextProvider;
    private final DomibusPropertyProvider domibusPropertyProvider;

    public RetryJobContext(DomainContextProvider domainContextProvider, DomibusPropertyProvider domibusPropertyProvider) {
        this.domainContextProvider = domainContextProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }


    static final class ResolvedLeg {
        private final LegConfiguration legConfiguration;
        private final boolean cacheable;

        private ResolvedLeg(LegConfiguration legConfiguration, boolean cacheable) {
            this.legConfiguration = legConfiguration;
            this.cacheable = cacheable;
        }

        static ResolvedLeg cacheable(LegConfiguration legConfiguration) {
            return new ResolvedLeg(legConfiguration, legConfiguration != null);
        }

        static ResolvedLeg uncacheable(LegConfiguration legConfiguration) {
            return new ResolvedLeg(legConfiguration, false);
        }

        LegConfiguration getLegConfiguration() {
            return legConfiguration;
        }

        boolean isCacheable() {
            return cacheable;
        }
    }

    public static final class RetryLegCache {

        volatile Map<MessageRoutingKey, LegConfiguration> cache = new ConcurrentHashMap<>();

        boolean isEnabled() {
            return cache != null;
        }

        void reset(boolean cacheEnabled) {
            if (cache != null) {
                // Create a new map. Do not clear the old map: a resolver may hold one of its locks while waiting for PMode refresh.
                cache = cacheEnabled ? new ConcurrentHashMap<>() : null;
            }
        }

        public LegConfiguration computeIfAbsent(MessageRoutingKey routingKey, Supplier<ResolvedLeg> resolver) {
            final Map<MessageRoutingKey, LegConfiguration> cache = this.cache;
            if (cache == null) {
                LOG.trace("Caching is disabled");
                ResolvedLeg resolved = resolver.get();
                return resolved == null ? null : resolved.getLegConfiguration();
            }

            LegConfiguration cached = cache.get(routingKey);
            if (cached != null) {
                LOG.trace("Returning cached leg configuration for routing key [{}]: [{}]", routingKey, cached.getName());
                return cached;
            }
            ResolvedLeg resolved = resolver.get();
            LegConfiguration leg = resolved == null ? null : resolved.getLegConfiguration();
            if (leg != null && resolved.isCacheable()) {
                cache.put(routingKey, leg);
                LOG.trace("Cached resolved leg configuration for routing key [{}]: [{}]", routingKey, leg.getName());
            } else {
                LOG.trace("Returning uncached resolved leg configuration for routing key [{}]: [{}]", routingKey, leg == null ? null : leg.getName());
            }
            return leg;
        }
    }

    public synchronized RetryJobContext.RetryLegCache createCache(String domainCode) {
        // Read and register under the same lock as notifications, so a property change cannot be missed between them.
        boolean cachingEnabled = domibusPropertyProvider.getBooleanProperty(new Domain(domainCode, domainCode), DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED);
        if (!cachingEnabled) {
            LOG.debug("Retry leg configuration caching is disabled for domain [{}]", domainCode);
            return null;
        }
        RetryJobContext.RetryLegCache cache = new RetryJobContext.RetryLegCache();
        domainCaches.put(domainCode, cache);
        return cache;
    }

    public void removeCache(String domainCode) {
        domainCaches.remove(domainCode);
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

        @Override
        public String toString() {
            return "MessageRoutingKey{" +
                    "parts=" + Arrays.toString(parts) +
                    '}';
        }
    }

    @Override
    public void onRefreshPMode() {
        Domain domain = domainContextProvider.getCurrentDomainSafely();
        if (domain == null) {
            LOG.warn("PMode refresh outside an MDC domain context; skipping retry leg configuration cache reset");
            return;
        }
        resetCache(domain.getCode());
    }

    @Override
    public boolean handlesProperty(String propertyName) {
        return DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED.equals(propertyName)
                || DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED.equals(propertyName)
                || DOMIBUS_PMODE_LEGCONFIGURATION_MPC_VALIDATION_ENABLED.equals(propertyName)
                || DOMIBUS_PMODE_LEGCONFIGURATION_MPC_ENABLED.equals(propertyName)
                || StringUtils.startsWithIgnoreCase(propertyName, DOMIBUS_SECURITY_PROFILE);
    }

    @Override
    public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
        if (StringUtils.isNotBlank(domainCode)) {
            resetCache(domainCode);
        }
    }

    private synchronized void resetCache(String domainCode) {
        RetryJobContext.RetryLegCache cache = domainCaches.get(domainCode);
        if (cache != null) {
            boolean cachingEnabled = domibusPropertyProvider.getBooleanProperty(new Domain(domainCode, domainCode), DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED);
            cache.reset(cachingEnabled);
        }
    }

}
