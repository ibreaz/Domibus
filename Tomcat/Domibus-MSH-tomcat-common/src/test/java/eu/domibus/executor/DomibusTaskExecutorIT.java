package eu.domibus.executor;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.ExecutorWaitPolicy;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_TASK_EXECUTOR_BEAN_NAME;

/**
 * Verifies task execution through the Spring-configured Tomcat executors.
 *
 * @author Ion Perpegel
 * @author Cosmin Baciu
 * @since 5.2
 */
public class DomibusTaskExecutorIT extends AbstractTomcatTestIT {

    private final static DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusTaskExecutorIT.class);

    @Autowired
    @Qualifier(DOMIBUS_TASK_EXECUTOR_BEAN_NAME)
    private ThreadPoolTaskExecutor threadPoolTaskExecutor;

    @Test
    public void normalCallableUsesConfiguredTaskExecutorWithDomainContext() {
        Domain currentDomain = domainContextProvider.getCurrentDomain();
        Thread callerThread = Thread.currentThread();
        String threadNamePrefix = threadPoolTaskExecutor.getThreadNamePrefix();
        Callable<Thread> task = () -> {
            try {
                Assertions.assertEquals(currentDomain, domainContextProvider.getCurrentDomain());
                Assertions.assertEquals(currentDomain.getCode(), LOG.getMDC(DomibusLogger.MDC_DOMAIN));
                return Thread.currentThread();
            } finally {
                domainContextProvider.clearCurrentDomain();
            }
        };

        Thread executionThread = domainTaskExecutor.submitCallable(task, currentDomain, null,
                ExecutorWaitPolicy.WAIT, 10L, TimeUnit.SECONDS, null);

        Assertions.assertNotNull(executionThread);
        Assertions.assertNotSame(callerThread, executionThread);
        String executionThreadName = executionThread.getName();
        Assertions.assertTrue(executionThreadName.startsWith(threadNamePrefix),
                "Ordinary callables must use the normal task executor, not the long-running Quartz pool");
        Assertions.assertEquals(currentDomain, domainContextProvider.getCurrentDomain());
    }

    @Test
    public void testLongRunningTaskException() throws InterruptedException {
        final Map<String, Boolean> outcome = new HashMap<>();
        outcome.put("outcome", true);

        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        domainTaskExecutor.submitLongRunningTask(
                () -> {
                    throw new DomibusPropertyException("Business error");
                },
                currentDomain,
                null,
                (exception) -> {
                    outcome.put("outcome", false);
                });
        // need this sleep so that the exception handler can finish executing on the other thread and set the outcome
        Thread.sleep(500);
        Assertions.assertFalse(outcome.get("outcome"));
    }

}
