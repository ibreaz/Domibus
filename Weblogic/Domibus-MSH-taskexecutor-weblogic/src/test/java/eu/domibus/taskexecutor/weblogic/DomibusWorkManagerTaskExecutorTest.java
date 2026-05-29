package eu.domibus.taskexecutor.weblogic;

import commonj.work.WorkException;
import commonj.work.WorkListener;
import commonj.work.WorkManager;
import commonj.work.WorkRejectedException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.SchedulingException;
import org.springframework.scheduling.commonj.DelegatingWork;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 */
@ExtendWith(MockitoExtension.class)
public class DomibusWorkManagerTaskExecutorTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusWorkManagerTaskExecutorTest.class);

    @InjectMocks
    DomibusWorkManagerTaskExecutor domibusWorkManagerTaskExecutor;

    @Mock
    WorkManager workManager;
    @Mock
    WorkListener workListener;
    @Mock
    Runnable task;
    @Mock
    Callable callable;
    @Mock
    FutureTask futureTask;

    @BeforeEach
    void setUp() {
        // No-op, fields are injected by Mockito
    }

    @Test
    public void testExecuteWithNoWorkManager() {
        domibusWorkManagerTaskExecutor.workManager = null;
        Assertions.assertThrows(IllegalStateException.class, () -> domibusWorkManagerTaskExecutor.execute(task));
    }

    @Test
    public void testExecuteWithWorkManager() throws Exception {
        domibusWorkManagerTaskExecutor.workManager = workManager;
        domibusWorkManagerTaskExecutor.execute(task);
        verify(workManager, times(1)).schedule(any(DomibusDelegatingWork.class), eq(workListener));
    }

    @Test
    public void testExecuteWithWorkManagerWhenExceptionsAreThrown() throws Exception {
        domibusWorkManagerTaskExecutor.workManager = workManager;
        doThrow(new WorkRejectedException()).doThrow(new WorkException()).when(workManager).schedule(any(DomibusDelegatingWork.class), eq(workListener));
        try {
            domibusWorkManagerTaskExecutor.execute(task);
            fail("It should have thrown " + TaskRejectedException.class.getCanonicalName());
        } catch (TaskRejectedException e) {
            LOG.debug(TaskRejectedException.class.getCanonicalName() + " has been catched: " + e.getMessage());
        }
        try {
            domibusWorkManagerTaskExecutor.execute(task);
            fail("It should have thrown " + SchedulingException.class.getCanonicalName());
        } catch (SchedulingException e) {
            LOG.debug(SchedulingException.class.getCanonicalName() + " has been catched: " + e.getMessage());
        }
    }

    @Test
    public void testExecuteWithWorkManagerAndWorkListener() throws Exception {
        domibusWorkManagerTaskExecutor.workManager = workManager;
        domibusWorkManagerTaskExecutor.workListener = workListener;
        domibusWorkManagerTaskExecutor.execute(task);
        verify(workManager, times(1)).schedule(any(DelegatingWork.class), eq(workListener));
    }

    @Test
    public void testExecuteWithStartTimeout() throws Exception {
        DomibusWorkManagerTaskExecutor spyExecutor = Mockito.spy(domibusWorkManagerTaskExecutor);
        doNothing().when(spyExecutor).execute(task);
        spyExecutor.execute(task, 5);
        verify(spyExecutor, times(1)).execute(task);
    }

    @Test
    public void testSubmitRunnable() throws Exception {
        DomibusWorkManagerTaskExecutor spyExecutor = Mockito.spy(domibusWorkManagerTaskExecutor);
        doNothing().when(spyExecutor).execute(any(FutureTask.class));
        spyExecutor.submit(task);
        verify(spyExecutor, times(1)).execute(any(FutureTask.class));
    }

    @Test
    public void testSubmitCallable() throws Exception {
        DomibusWorkManagerTaskExecutor spyExecutor = Mockito.spy(domibusWorkManagerTaskExecutor);
        doNothing().when(spyExecutor).execute(any(FutureTask.class));
        spyExecutor.submit(callable);
        verify(spyExecutor, times(1)).execute(any(FutureTask.class));
    }

    @Test
    public void testPrefersShortLivedTasks() {
        assertTrue(domibusWorkManagerTaskExecutor.prefersShortLivedTasks());
    }
}
