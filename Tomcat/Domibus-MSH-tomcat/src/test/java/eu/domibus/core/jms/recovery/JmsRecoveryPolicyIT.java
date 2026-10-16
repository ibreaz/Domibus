package eu.domibus.core.jms.recovery;

import eu.domibus.api.multitenancy.Domain;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.test.common.DomibusMTDomains.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoveryPolicyIT extends AbstractJmsRecoveryIT {

    @Test
    void exhaustedRetentionDefaultsToSixtyDaysAndCanBeChangedOrDisabledPerDomain() {
        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
        assertEquals(TimeUnit.DAYS.toMillis(60), jmsRecoveryPolicy.getExhaustedRetentionMillis());
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_EXHAUSTED_RETENTION_DAYS, "0");
        assertEquals(0, jmsRecoveryPolicy.getExhaustedRetentionMillis());

        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_RED));
        assertEquals(TimeUnit.DAYS.toMillis(60), jmsRecoveryPolicy.getExhaustedRetentionMillis());
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_EXHAUSTED_RETENTION_DAYS, "30");
        assertEquals(TimeUnit.DAYS.toMillis(30), jmsRecoveryPolicy.getExhaustedRetentionMillis());
        domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
        assertEquals(0, jmsRecoveryPolicy.getExhaustedRetentionMillis());
    }

    @Test
    void recoveryIsEnabledByDefaultAndCanBeChangedForEachDomainAtRuntime() {
        Domain originalDomain = domainContextProvider.getCurrentDomain();
        try {
            domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
            assertTrue(jmsRecoveryPolicy.isRecoveryEnabled());
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
            assertFalse(jmsRecoveryPolicy.isRecoveryEnabled());

            domainContextProvider.setCurrentDomain(getDomain(DOMAIN_RED));
            assertTrue(jmsRecoveryPolicy.isRecoveryEnabled());
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "false");
            assertFalse(jmsRecoveryPolicy.isRecoveryEnabled());

            domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ENABLED, "true");
            assertTrue(jmsRecoveryPolicy.isRecoveryEnabled());
            domainContextProvider.setCurrentDomain(getDomain(DOMAIN_RED));
            assertFalse(jmsRecoveryPolicy.isRecoveryEnabled());
        } finally {
            domainContextProvider.setCurrentDomain(originalDomain);
        }
    }

    @Test
    void retryBackoffUsesRuntimePropertyChanges() {
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_DELAY, "5");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MULTIPLIER, "2");
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_DELAY, "300");

        assertEquals(5000, jmsRecoveryPolicy.calculateRetryDelayMillis(1));
        assertEquals(10000, jmsRecoveryPolicy.calculateRetryDelayMillis(2));
        assertEquals(300000, jmsRecoveryPolicy.calculateRetryDelayMillis(7));

        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MULTIPLIER, "1");
        assertEquals(5000, jmsRecoveryPolicy.calculateRetryDelayMillis(7));
        setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_DELAY, "10");
        assertEquals(10000, jmsRecoveryPolicy.calculateRetryDelayMillis(1));
    }

    @Test
    void recoveryPolicyUsesCurrentDomainProperties() {
        Domain originalDomain = domainContextProvider.getCurrentDomain();
        try {
            domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_AGE, "21600");
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_BATCH_SIZE, "12");
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ALERT_SECONDS, "60");
            domainContextProvider.setCurrentDomain(getDomain(DOMAIN_RED));
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_RETRY_MAX_AGE, "3600");
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_BATCH_SIZE, "3");
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_ALERT_SECONDS, "30");

            assertEquals(3600000L, jmsRecoveryPolicy.getMaxRecoveryAgeMillis());
            assertEquals(3, jmsRecoveryPolicy.getMaxBatchesPerScan());
            assertEquals(30000L, jmsRecoveryPolicy.getOverdueThresholdMillis());
            domainContextProvider.setCurrentDomain(getDomain(DOMAIN_DEFAULT));
            assertEquals(21600000L, jmsRecoveryPolicy.getMaxRecoveryAgeMillis());
            assertEquals(12, jmsRecoveryPolicy.getMaxBatchesPerScan());
            assertEquals(60000L, jmsRecoveryPolicy.getOverdueThresholdMillis());
        } finally {
            domainContextProvider.setCurrentDomain(originalDomain);
        }
    }
}
