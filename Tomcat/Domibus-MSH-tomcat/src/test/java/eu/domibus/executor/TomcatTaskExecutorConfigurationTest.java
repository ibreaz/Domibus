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
    public void simpleThreadPoolTaskExecutor(@Mock DomibusPropertyProvider domibusPropertyProvider) {
        int threadCount = 20;
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_THREAD_COUNT)).thenReturn(threadCount);

        final SimpleThreadPoolTaskExecutor simpleThreadPoolTaskExecutor = tomcatTaskExecutorConfiguration.simpleThreadPoolTaskExecutor(domibusPropertyProvider);
        Assertions.assertEquals(threadCount, simpleThreadPoolTaskExecutor.getThreadCount());
    }

    @Test
    public void simpleThreadPoolMshTaskExecutor(@Mock DomibusPropertyProvider domibusPropertyProvider) {
        int threadCount = 35;
        when(domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_TASK_EXECUTOR_THREAD_COUNT)).thenReturn(threadCount);

        final SimpleThreadPoolTaskExecutor simpleThreadPoolTaskExecutor = tomcatTaskExecutorConfiguration.simpleThreadPoolMshTaskExecutor(domibusPropertyProvider);
        Assertions.assertEquals(threadCount, simpleThreadPoolTaskExecutor.getThreadCount());
    }


}
