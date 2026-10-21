package eu.domibus.core.scheduler;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.lock.DbClusterSynchronizedRunnableFactory;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.core.plugin.BackendConnectorProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.quartz.*;
import org.quartz.impl.JobDetailImpl;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.*;

/**
 * JUnit for {@link DomibusQuartzStarter}
 *
 * @author Catalin Enache, Soumya Chandran
 * @version 1.0
 * @since 3.3.2
 */
@ExtendWith(MockitoExtension.class)
public class DomibusQuartzStarterTest {
    // Local stub class for Job to avoid reflection and casting issues
    private static class StubJob implements Job {
        @Override
        public void execute(JobExecutionContext context) {
            // no-op
        }
    }

    private final String groupName = "DEFAULT";

    private final List<String> jobGroups = Collections.singletonList(groupName);

    private final Set<JobKey> jobKeys = new HashSet<>();

    private final JobKey jobKey1 = new JobKey("retryWorkerJob", groupName);

    private final JobKey jobKey2 = new JobKey("retryWorkerJob1", groupName);

    @InjectMocks
    private DomibusQuartzStarter domibusQuartzStarter;

    @Mock
    protected DomibusSchedulerFactory domibusSchedulerFactory;

    @Mock
    protected BackendConnectorProvider backendConnectorProvider;

    @Mock
    protected DomainService domainService;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    protected Scheduler scheduler;


    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @BeforeEach
    public void setUp() throws Exception {
        jobKeys.add(jobKey1);
    }

    @Test
    public void checkSchedulerJobs_ValidConfig_NoJobDeleted() throws Exception {
        JobDetailImpl jobDetail = Mockito.mock(JobDetailImpl.class);
        Mockito.when(scheduler.getJobGroupNames()).thenReturn(jobGroups);
        Mockito.when(scheduler.getJobKeys(GroupMatcher.jobGroupEquals(groupName))).thenReturn(jobKeys);
        Mockito.when(scheduler.getJobDetail(jobKey1)).thenReturn(jobDetail);
        Mockito.<Class<? extends Job>>when(jobDetail.getJobClass()).thenReturn((Class<? extends Job>) StubJob.class);
        // scheduler.getSchedulerName() is called but its result is not used, so we can just stub it
        Mockito.when(scheduler.getSchedulerName()).thenReturn("TestScheduler");

        domibusQuartzStarter.checkSchedulerJobs(scheduler);

        // No job should be deleted, so verify deleteJob is not called
        Mockito.verify(scheduler, Mockito.never()).deleteJob(Mockito.any(JobKey.class));
    }

    @Test
    public void checkSchedulerJob_InvalidConfig_JobDeleted() throws Exception {
        JobDetailImpl jobDetail = Mockito.mock(JobDetailImpl.class);
        SchedulerException se = new SchedulerException(new ClassNotFoundException("required class was not found: eu.domibus.core.ebms3.sender.retry.SendRetryWorker"));
        // getJobClass does not declare SchedulerException, so it is thrown from getJobDetail instead
        Mockito.when(scheduler.getJobDetail(jobKey1)).thenThrow(se);

        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        Mockito.doNothing().when(spyStarter).deleteSchedulerJob(scheduler, jobKey1, se);

        spyStarter.checkSchedulerJob(scheduler, jobKey1);

        Mockito.verify(spyStarter, Mockito.times(1)).deleteSchedulerJob(scheduler, jobKey1, se);
    }

    @Test
    public void checkJobsAndStartSchedulerTest() throws Exception {
        Domain domain = Mockito.mock(Domain.class);
        Scheduler schedulerMock = Mockito.mock(Scheduler.class);
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        Mockito.doReturn(schedulerMock).when(domibusSchedulerFactory).createScheduler(domain);
        Mockito.doNothing().when(spyStarter).checkSchedulerJobs(schedulerMock);
        // without a current domain the service falls back to the empty general scheduler list
        Mockito.when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain);

        spyStarter.schedulers.put(domain, schedulerMock);
        spyStarter.checkJobsAndStartScheduler(domain);
        Mockito.verify(schedulerMock, Mockito.times(1)).start();
    }

    @Test
    public void checkSchedulerJobsByTriggerGroupTest() throws Exception {
        Scheduler schedulerMock = Mockito.mock(Scheduler.class);
        TriggerKey triggerKey = Mockito.mock(TriggerKey.class);
        Trigger trigger = Mockito.mock(Trigger.class);
        JobKey jobKey = Mockito.mock(JobKey.class);
        JobDetail jobDetail = Mockito.mock(JobDetail.class);
        String triggerGroup = "retryWorker";
        Set<TriggerKey> triggerKeys = new HashSet<>();
        triggerKeys.add(triggerKey);
        Mockito.when(schedulerMock.getTriggerKeys(GroupMatcher.triggerGroupEquals(triggerGroup))).thenReturn(triggerKeys);
        Mockito.when(schedulerMock.getTrigger(triggerKey)).thenReturn(trigger);
        Mockito.when(trigger.getJobKey()).thenReturn(jobKey);
        // getJobClass does not declare SchedulerException, so it is thrown from getJobDetail instead
        Mockito.when(schedulerMock.getJobDetail(jobKey)).thenThrow(new SchedulerException());

        domibusQuartzStarter.checkSchedulerJobsByTriggerGroup(schedulerMock, triggerGroup);
        Mockito.verify(schedulerMock, Mockito.never()).deleteJob(jobKey);
    }

    @Test
    public void test_markJobForDeletionByDomain() {
        Domain domain = Mockito.mock(Domain.class);
        String jobNameToDelete = "job1";
        domibusQuartzStarter.markJobForDeletionByDomain(domain, jobNameToDelete);

        // DomibusDomainQuartzJob does not implement equals, so compare on its fields
        Assertions.assertTrue(domibusQuartzStarter.jobsToDelete.stream()
                .anyMatch(job -> job.getDomain() == domain && jobNameToDelete.equals(job.getQuartzJob())));
    }


    @Test
    public void test_deleteJobByDomain() throws SchedulerException {
        Domain domain = Mockito.mock(Domain.class);
        Scheduler schedulerMock = Mockito.mock(Scheduler.class);
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        spyStarter.schedulers.put(domain, schedulerMock);
        Mockito.doReturn("domain1").when(domain).getCode();
        Mockito.doReturn(jobKey1).when(spyStarter).findJob(schedulerMock, "job1");
        Mockito.doNothing().when(spyStarter).deleteSchedulerJob(schedulerMock, jobKey1, null);

        spyStarter.deleteJobByDomain(domain, "job1");
        Mockito.verify(spyStarter, Mockito.times(1)).deleteSchedulerJob(schedulerMock, jobKey1, null);
    }

    @Test
    public void pauseJobTest()  {
        Domain domain = Mockito.mock(Domain.class);
        String jobName = "job1";
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        Mockito.doNothing().when(spyStarter).pauseJobs(domain, jobName);
        spyStarter.pauseJob(domain, jobName);
        Mockito.verify(spyStarter, Mockito.times(1)).pauseJobs(domain, jobName);
    }

    @Test
    public void resumeJobTest()  {
        Domain domain = Mockito.mock(Domain.class);
        String jobName = "job1";
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        Mockito.doNothing().when(spyStarter).resumeJobs(domain, jobName);
        spyStarter.resumeJob(domain, jobName);
        Mockito.verify(spyStarter, Mockito.times(1)).resumeJobs(domain, jobName);
    }

    @Test
    public void pauseJobsTest() throws SchedulerException {
        Domain domain = Mockito.mock(Domain.class);
        Scheduler schedulerMock = Mockito.mock(Scheduler.class);
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        spyStarter.schedulers.put(domain, schedulerMock);
        Mockito.doReturn(jobKey1).when(spyStarter).findJob(schedulerMock, "job1");
        Mockito.doReturn(jobKey2).when(spyStarter).findJob(schedulerMock, "job2");

        spyStarter.pauseJobs(domain, "job1", "job2");
        Mockito.verify(schedulerMock, Mockito.times(1)).pauseJob(jobKey1);
        Mockito.verify(schedulerMock, Mockito.times(1)).pauseJob(jobKey2);
    }

    @Test
    public void resumeJobsTest() throws SchedulerException {
        Domain domain = Mockito.mock(Domain.class);
        Scheduler schedulerMock = Mockito.mock(Scheduler.class);
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        spyStarter.schedulers.put(domain, schedulerMock);
        Mockito.doReturn(jobKey1).when(spyStarter).findJob(schedulerMock, "job1");
        Mockito.doReturn(jobKey2).when(spyStarter).findJob(schedulerMock, "job2");

        spyStarter.resumeJobs(domain, "job1", "job2");
        Mockito.verify(schedulerMock, Mockito.times(1)).resumeJob(jobKey1);
        Mockito.verify(schedulerMock, Mockito.times(1)).resumeJob(jobKey2);
    }

    @Test
    public void resumeJobsNotFoundTest() throws SchedulerException {
        Domain domain = Mockito.mock(Domain.class);
        Scheduler schedulerMock = Mockito.mock(Scheduler.class);
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        spyStarter.schedulers.put(domain, schedulerMock);
        Mockito.doReturn(jobKey1).when(spyStarter).findJob(schedulerMock, "job1");
        Mockito.doReturn(null).when(spyStarter).findJob(schedulerMock, "job2");

        spyStarter.resumeJobs(domain, "job1", "job2");
        Mockito.verify(schedulerMock, Mockito.times(1)).resumeJob(jobKey1);
        Mockito.verify(schedulerMock, Mockito.never()).resumeJob(jobKey2);
    }

    @Test
    public void pauseJobsNotFoundTest() throws SchedulerException {
        Domain domain = Mockito.mock(Domain.class);
        Scheduler schedulerMock = Mockito.mock(Scheduler.class);
        DomibusQuartzStarter spyStarter = Mockito.spy(domibusQuartzStarter);
        spyStarter.schedulers.put(domain, schedulerMock);
        Mockito.doReturn(jobKey1).when(spyStarter).findJob(schedulerMock, "job1");
        Mockito.doReturn(null).when(spyStarter).findJob(schedulerMock, "job2");

        spyStarter.pauseJobs(domain, "job1", "job2");
        Mockito.verify(schedulerMock, Mockito.times(1)).pauseJob(jobKey1);
        Mockito.verify(schedulerMock, Mockito.never()).pauseJob(jobKey2);
    }
}
