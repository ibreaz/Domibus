package eu.domibus.executor;

import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.executor.tomcat.TomcatTaskExecutorConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.quartz.SimpleThreadPoolTaskExecutor;

import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TomcatTaskExecutorConfigurationTest {

    @InjectMocks
    TomcatTaskExecutorConfiguration tomcatTaskExecutorConfiguration;

    @Test
    public void taskExecutor(@Mock DomibusPropertyProvider domibusPropertyProvider) {
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_CORE_POOL_SIZE)).thenReturn(300);
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_MAX_POOL_SIZE)).thenReturn(2000);
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_QUEUE_CAPACITY)).thenReturn(0);
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_KEEP_ALIVE_SECONDS)).thenReturn(60);

        ThreadPoolTaskExecutor taskExecutor = tomcatTaskExecutorConfiguration.taskExecutor(domibusPropertyProvider);

        Assertions.assertEquals(300, taskExecutor.getCorePoolSize());
        Assertions.assertEquals(2000, taskExecutor.getMaxPoolSize());
        Assertions.assertEquals(0, taskExecutor.getQueueCapacity());
        Assertions.assertEquals(60, taskExecutor.getKeepAliveSeconds());
        Assertions.assertEquals("domibus-task-", taskExecutor.getThreadNamePrefix());
    }

    @Test
    public void quartzThreadPoolTaskExecutor(@Mock DomibusPropertyProvider domibusPropertyProvider) {
        int threadCount = 40;
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.QUARTZ_TASK_EXECUTOR_THREAD_COUNT)).thenReturn(threadCount);

        SimpleThreadPoolTaskExecutor taskExecutor = tomcatTaskExecutorConfiguration.quartzThreadPoolTaskExecutor(domibusPropertyProvider);

        Assertions.assertEquals(threadCount, taskExecutor.getThreadCount());
    }

    @Test
    public void simpleThreadPoolMshTaskExecutor(@Mock DomibusPropertyProvider domibusPropertyProvider) {
        int threadCount = 35;
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_TASK_EXECUTOR_THREAD_COUNT)).thenReturn(threadCount);

        final SimpleThreadPoolTaskExecutor simpleThreadPoolTaskExecutor = tomcatTaskExecutorConfiguration.simpleThreadPoolMshTaskExecutor(domibusPropertyProvider);
        Assertions.assertEquals(threadCount, simpleThreadPoolTaskExecutor.getThreadCount());
    }
}
