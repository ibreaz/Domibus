package eu.domibus.taskexecutor.wildfly;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.core.task.TaskRejectedException;

import jakarta.enterprise.concurrent.ManagedExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * @author Cosmin Baciu
 */
@ExtendWith(MockitoExtension.class)
public class DomibusWildFlyTaskExecutorTest {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusWildFlyTaskExecutorTest.class);

    @InjectMocks
    DomibusWildFlyTaskExecutor domibusWildFlyTaskExecutor;

    @Mock
    ManagedExecutorService managedExecutorService;

    @Test
    public void testExecuteWithNoExecutorService() {
        Runnable task = Mockito.mock(Runnable.class);
        domibusWildFlyTaskExecutor.setExecutorService(null);
        Assertions.assertThrows(IllegalStateException.class, () -> domibusWildFlyTaskExecutor.execute(task));
    }

    @Test
    public void testExecuteWithWorkManager() {
        Runnable task = Mockito.mock(Runnable.class);
        domibusWildFlyTaskExecutor.setExecutorService(managedExecutorService);
        domibusWildFlyTaskExecutor.execute(task);
        Mockito.verify(managedExecutorService, Mockito.times(1)).execute(task);
    }

    @Test
    public void testExecuteWithWorkManagerWhenExceptionsAreThrown() {
        Runnable task = Mockito.mock(Runnable.class);
        domibusWildFlyTaskExecutor.setExecutorService(managedExecutorService);
        Mockito.doThrow(new RejectedExecutionException()).when(managedExecutorService).execute(task);
        try {
            domibusWildFlyTaskExecutor.execute(task);
            fail("It should have thrown " + TaskRejectedException.class.getCanonicalName());
        } catch (TaskRejectedException e) {
            LOG.debug(TaskRejectedException.class.getCanonicalName() + " has been catched: " + e.getMessage());
        }
    }

    @Test
    public void testExecuteWithStartTimeout() {
        Runnable task = Mockito.mock(Runnable.class);
        DomibusWildFlyTaskExecutor spyExecutor = Mockito.spy(domibusWildFlyTaskExecutor);
        Mockito.doNothing().when(spyExecutor).execute(task);
        spyExecutor.execute(task, 5);
        Mockito.verify(spyExecutor, Mockito.times(1)).execute(task);
    }

    @Test
    public void testSubmitRunnable() {
        Runnable task = Mockito.mock(Runnable.class);
        DomibusWildFlyTaskExecutor spyExecutor = Mockito.spy(domibusWildFlyTaskExecutor);
        spyExecutor.setExecutorService(managedExecutorService);
        spyExecutor.submit(task);
        Mockito.verify(managedExecutorService, Mockito.times(1)).execute(Mockito.any(FutureTask.class));
    }

    @Test
    public void testSubmitCallable() {
        Callable<?> callable = Mockito.mock(Callable.class);
        DomibusWildFlyTaskExecutor spyExecutor = Mockito.spy(domibusWildFlyTaskExecutor);
        spyExecutor.setExecutorService(managedExecutorService);
        spyExecutor.submit(callable);
        Mockito.verify(managedExecutorService, Mockito.times(1)).execute(Mockito.any(FutureTask.class));
    }

    @Test
    public void testPrefersShortLivedTasks() {
        assertTrue(domibusWildFlyTaskExecutor.prefersShortLivedTasks());
    }
}
