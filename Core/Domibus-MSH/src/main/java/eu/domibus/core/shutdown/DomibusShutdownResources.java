package eu.domibus.core.shutdown;

import eu.domibus.core.jms.MessageListenerContainerInitializer;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import org.quartz.Scheduler;
import org.springframework.context.ApplicationContext;
import org.springframework.jms.config.JmsListenerEndpointRegistry;
import org.springframework.jms.listener.MessageListenerContainer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.quartz.SimpleThreadPoolTaskExecutor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME;

/**
 * Resolves application resources using non-eager type lookup during shutdown.
 * Collects existing resources for shutdown and removes duplicates shared by multiple sources.
 * Configuration changes must finish before shutdown begins so these snapshots include every managed resource.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class DomibusShutdownResources {

    private final ApplicationContext applicationContext;

    public DomibusShutdownResources(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /** Returns existing listeners from Spring beans, domains, plugins and annotation registrations without duplicates. */
    public List<MessageListenerContainer> getListenerContainersForShutdown() {
        Map<String, MessageListenerContainer> listenerContainers = applicationContext.getBeansOfType(MessageListenerContainer.class, false, false);
        Set<MessageListenerContainer> result = new LinkedHashSet<>(listenerContainers.values());
        List<MessageListenerContainerInitializer> listenerContainerInitializers = getListenerContainerInitializers();
        for (MessageListenerContainerInitializer messageListenerContainerInitializer : listenerContainerInitializers) {
            List<MessageListenerContainer> listenerContainersToStop = messageListenerContainerInitializer.getListenerContainersForShutdown();
            result.addAll(listenerContainersToStop);
        }
        Map<String, JmsListenerEndpointRegistry> listenerEndpointRegistries = applicationContext.getBeansOfType(JmsListenerEndpointRegistry.class, false, false);
        for (JmsListenerEndpointRegistry jmsListenerEndpointRegistry : listenerEndpointRegistries.values()) {
            result.addAll(jmsListenerEndpointRegistry.getListenerContainers());
        }
        return new ArrayList<>(result);
    }

    /** Returns existing Spring and domain/general schedulers without duplicates. */
    public List<Scheduler> getSchedulersForShutdown() {
        Map<String, Scheduler> schedulers = applicationContext.getBeansOfType(Scheduler.class, false, false);
        Set<Scheduler> result = new LinkedHashSet<>(schedulers.values());
        List<DomibusQuartzStarter> quartzStarters = getQuartzStarters();
        for (DomibusQuartzStarter domibusQuartzStarter : quartzStarters) {
            List<Scheduler> schedulersToStop = domibusQuartzStarter.getSchedulersForShutdown();
            result.addAll(schedulersToStop);
        }
        return new ArrayList<>(result);
    }

    /** Returns listener initializers that hold domain and plugin containers outside singleton Spring beans. */
    public List<MessageListenerContainerInitializer> getListenerContainerInitializers() {
        Map<String, MessageListenerContainerInitializer> listenerContainerInitializers = applicationContext.getBeansOfType(MessageListenerContainerInitializer.class, false, false);
        return new ArrayList<>(listenerContainerInitializers.values());
    }

    /** Returns scheduler starters that hold existing domain and general schedulers. */
    public List<DomibusQuartzStarter> getQuartzStarters() {
        Map<String, DomibusQuartzStarter> quartzStarters = applicationContext.getBeansOfType(DomibusQuartzStarter.class, false, false);
        return new ArrayList<>(quartzStarters.values());
    }

    public List<ThreadPoolTaskExecutor> getTaskExecutors() {
        Map<String, ThreadPoolTaskExecutor> taskExecutors = applicationContext.getBeansOfType(ThreadPoolTaskExecutor.class, false, false);
        return new ArrayList<>(taskExecutors.values());
    }

    /** Returns the pool that runs Quartz infrastructure and Domibus long-running operations, when present. */
    public SimpleThreadPoolTaskExecutor getLongRunningTaskExecutor() {
        Map<String, SimpleThreadPoolTaskExecutor> taskExecutors = applicationContext.getBeansOfType(SimpleThreadPoolTaskExecutor.class, false, false);
        return taskExecutors.get(DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME);
    }

    /** Returns the other SimpleThreadPool executors, including the MSH/CXF pool, without duplicates. */
    public List<SimpleThreadPoolTaskExecutor> getRemainingSimpleTaskExecutors(SimpleThreadPoolTaskExecutor longRunningTaskExecutor) {
        Map<String, SimpleThreadPoolTaskExecutor> taskExecutors = applicationContext.getBeansOfType(SimpleThreadPoolTaskExecutor.class, false, false);
        Set<SimpleThreadPoolTaskExecutor> result = new LinkedHashSet<>(taskExecutors.values());
        result.remove(longRunningTaskExecutor);
        return new ArrayList<>(result);
    }
}
