package eu.domibus.core.jms.recovery;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.core.scheduler.DomibusQuartzJobBean;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@DisallowConcurrentExecution
public class JmsRecoveryJob extends DomibusQuartzJobBean {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryJob.class);

    @Autowired
    private JmsRecoveryBatchProcessor jmsRecoveryBatchProcessor;

    @Override
    protected void executeJob(JobExecutionContext context, Domain domain) {
        LOG.debug("Starting JMS recovery job for domain [{}]", domain.getCode());
        jmsRecoveryBatchProcessor.recoverPendingBatches(domain);
        LOG.debug("Completed JMS recovery job for domain [{}]", domain.getCode());
    }
}
