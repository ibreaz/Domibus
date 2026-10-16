package eu.domibus.core.jms.recovery;

import eu.domibus.api.multitenancy.Domain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quartz.CronTrigger;
import org.quartz.JobDetail;
import org.quartz.Trigger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_CRON;
import static eu.domibus.test.common.DomibusMTDomains.getDomain;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class JmsRecoverySchedulerConfigurationIT extends AbstractJmsRecoveryIT {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    @Qualifier("jmsRecoveryJob")
    private JobDetail jmsRecoveryJob;

    @ParameterizedTest
    @ValueSource(strings = {"default", "red"})
    void createsDomainRecoveryTriggerUsingCurrentConfiguredCron(String domainCode) {
        Domain originalDomain = domainContextProvider.getCurrentDomain();
        try {
            domainContextProvider.setCurrentDomain(getDomain(domainCode));
            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_CRON, "0/15 * * * * ?");

            CronTrigger trigger = applicationContext.getBean("jmsRecoveryTrigger", CronTrigger.class);

            assertEquals("0/15 * * * * ?", trigger.getCronExpression());
            assertEquals(jmsRecoveryJob.getKey(), trigger.getJobKey());
            assertEquals(JmsRecoveryJob.class, jmsRecoveryJob.getJobClass());
            assertTrue(jmsRecoveryJob.isConcurrentExecutionDisallowed());
            assertTrue(jmsRecoveryJob.isDurable());

            setRecoveryProperty(DOMIBUS_JMS_RECOVERY_CRON, "0/30 * * * * ?");
            CronTrigger updatedTrigger = applicationContext.getBean("jmsRecoveryTrigger", CronTrigger.class);
            assertNotSame(trigger, updatedTrigger);
            assertEquals("0/30 * * * * ?", updatedTrigger.getCronExpression());
            assertEquals(jmsRecoveryJob.getKey(), updatedTrigger.getJobKey());
        } finally {
            domainContextProvider.setCurrentDomain(originalDomain);
        }
    }

    @Test
    void generalSchemaDoesNotGetRecoveryTrigger() {
        Domain originalDomain = domainContextProvider.getCurrentDomain();
        try {
            domainContextProvider.clearCurrentDomain();

            // Spring represents a null @Bean result internally; no Quartz trigger must be exposed.
            assertFalse(applicationContext.getBean("jmsRecoveryTrigger") instanceof Trigger);

            domainContextProvider.setCurrentDomain(originalDomain);
            assertInstanceOf(CronTrigger.class, applicationContext.getBean("jmsRecoveryTrigger"));
        } finally {
            domainContextProvider.setCurrentDomain(originalDomain);
        }
    }
}
