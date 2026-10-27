package eu.domibus.core.jms.recovery;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Read for each scan/attempt so domain property changes take effect without restarting.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component
public class JmsRecoveryPolicy {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryPolicy.class);

    private final DomibusPropertyProvider domibusPropertyProvider;

    public JmsRecoveryPolicy(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    public boolean isRecoveryEnabled() {
        return Boolean.TRUE.equals(domibusPropertyProvider.getBooleanProperty(DOMIBUS_JMS_RECOVERY_ENABLED));
    }

    public int getMaxBatchesPerScan() {
        return getPositiveIntegerProperty(DOMIBUS_JMS_RECOVERY_BATCH_SIZE);
    }

    public long getOverdueThresholdMillis() {
        return getPositiveIntegerProperty(DOMIBUS_JMS_RECOVERY_ALERT_SECONDS) * 1000L;
    }

    public long getMaxRecoveryAgeMillis() {
        return getPositiveIntegerProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_AGE) * 1000L;
    }

    public long getExhaustedRetentionMillis() {
        Integer days = domibusPropertyProvider.getIntegerProperty(DOMIBUS_JMS_RECOVERY_EXHAUSTED_RETENTION_DAYS);
        if (days == null || days < 0) {
            throw new DomibusPropertyException("JMS recovery property must not be negative: " + DOMIBUS_JMS_RECOVERY_EXHAUSTED_RETENTION_DAYS);
        }
        return TimeUnit.DAYS.toMillis(days);
    }

    public long calculateRetryDelayMillis(long attempts) {
        long initial = getPositiveIntegerProperty(DOMIBUS_JMS_RECOVERY_RETRY_DELAY) * 1000L;
        long maximum = getPositiveIntegerProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_DELAY) * 1000L;
        int multiplier = getPositiveIntegerProperty(DOMIBUS_JMS_RECOVERY_RETRY_MULTIPLIER);
        if (maximum < initial) {
            throw new DomibusPropertyException("JMS recovery maximum delay must be at least the initial delay");
        }
        if (multiplier == 1) {
            LOG.trace("Using constant JMS recovery retry delay [{}] ms after attempt [{}]: retry multiplier is [1]", initial, attempts);
            return initial;
        }
        long delay = initial;
        for (long attempt = 1; attempt < attempts && delay < maximum; attempt++) {
            delay = delay > maximum / multiplier ? maximum : Math.min(maximum, delay * multiplier);
        }
        LOG.trace("Calculated JMS recovery retry delay [{}] ms after attempt [{}]: initial delay [{}] ms, multiplier [{}], maximum delay [{}] ms",
                delay, attempts, initial, multiplier, maximum);
        return delay;
    }

    private int getPositiveIntegerProperty(String name) {
        Integer value = domibusPropertyProvider.getIntegerProperty(name);
        if (value == null || value <= 0) {
            throw new DomibusPropertyException("JMS recovery property must be positive: " + name);
        }
        return value;
    }
}
