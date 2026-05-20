package eu.domibus.core.alerts.job.multitenancy;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.alerts.service.AlertService;
import eu.domibus.core.alerts.service.EventService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import static org.mockito.Mockito.verify;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AlertCleanerSuperJobTest {
    @InjectMocks
    AlertCleanerSuperJob alertCleanerSuperJob;

    @Mock
    private AlertService alertService;

    @Mock
    private EventService eventService;

    @Mock
    private DomainService domainService;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context) {

        alertCleanerSuperJob.executeJob(context);
        verify(alertService).cleanAlerts();
        verify(eventService).cleanEvents();
    }
}
