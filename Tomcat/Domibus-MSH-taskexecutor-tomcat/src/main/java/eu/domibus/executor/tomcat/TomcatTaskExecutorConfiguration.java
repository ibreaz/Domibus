package eu.domibus.executor.tomcat;

import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.quartz.SimpleThreadPoolTaskExecutor;

import static eu.domibus.common.TaskExecutorConstants.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@Configuration
public class TomcatTaskExecutorConfiguration {

    private static final DomibusLogger LOGGER = DomibusLoggerFactory.getLogger(TomcatTaskExecutorConfiguration.class);

    @Bean(DOMIBUS_TASK_EXECUTOR_BEAN_NAME)
    public ThreadPoolTaskExecutor taskExecutor(DomibusPropertyProvider domibusPropertyProvider) {
        ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();

        Integer corePoolSize = domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_CORE_POOL_SIZE);
        Integer maxPoolSize = domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_MAX_POOL_SIZE);
        Integer queueCapacity = domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_QUEUE_CAPACITY);
        Integer keepAliveSeconds = domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_TASK_EXECUTOR_KEEP_ALIVE_SECONDS);

        taskExecutor.setCorePoolSize(corePoolSize);
        taskExecutor.setMaxPoolSize(maxPoolSize);
        taskExecutor.setQueueCapacity(queueCapacity);
        taskExecutor.setKeepAliveSeconds(keepAliveSeconds);
        taskExecutor.setAllowCoreThreadTimeOut(true);
        taskExecutor.setThreadNamePrefix("domibus-task-");

        LOGGER.info("Configured executor [{}] with corePoolSize [{}], maxPoolSize [{}], queueCapacity [{}], keepAliveSeconds [{}]",
                DOMIBUS_TASK_EXECUTOR_BEAN_NAME, corePoolSize, maxPoolSize, queueCapacity, keepAliveSeconds);

        return taskExecutor;
    }

    @Bean(DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME)
    public SimpleThreadPoolTaskExecutor quartzThreadPoolTaskExecutor(DomibusPropertyProvider domibusPropertyProvider) {
        SimpleThreadPoolTaskExecutor poolTaskExecutor = new SimpleThreadPoolTaskExecutor();

        Integer threadCount = domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.QUARTZ_TASK_EXECUTOR_THREAD_COUNT);
        LOGGER.info("Configured Quartz task executor property [{}] with [{}]", DomibusPropertyMetadataManagerSPI.QUARTZ_TASK_EXECUTOR_THREAD_COUNT, threadCount);

        poolTaskExecutor.setThreadCount(threadCount);
        return poolTaskExecutor;
    }

    @Bean(DOMIBUS_MSH_TASK_EXECUTOR_BEAN_NAME)
    public SimpleThreadPoolTaskExecutor simpleThreadPoolMshTaskExecutor(DomibusPropertyProvider domibusPropertyProvider) {
        SimpleThreadPoolTaskExecutor poolTaskExecutor = new SimpleThreadPoolTaskExecutor();

        Integer threadCount = domibusPropertyProvider.getIntegerProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_TASK_EXECUTOR_THREAD_COUNT);
        LOGGER.info("Configured property [{}] with [{}]", DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_TASK_EXECUTOR_THREAD_COUNT, threadCount);

        poolTaskExecutor.setThreadCount(threadCount);
        return poolTaskExecutor;
    }
}
