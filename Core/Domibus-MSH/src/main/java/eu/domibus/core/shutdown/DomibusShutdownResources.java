package eu.domibus.core.shutdown;

import eu.domibus.core.jms.MessageListenerContainerInitializer;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.jms.config.JmsListenerEndpointRegistry;
import org.springframework.jms.listener.MessageListenerContainer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolves application resources using non-eager type lookup during shutdown.
 * Collects existing resources for shutdown and removes duplicates shared by multiple sources.
 * Configuration changes must finish before shutdown begins so these snapshots include every managed resource.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class DomibusShutdownResources {

    private final ListableBeanFactory applicationContext;

    public DomibusShutdownResources(ListableBeanFactory applicationContext) {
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

    /** Returns listener initializers that hold domain and plugin containers outside singleton Spring beans. */
    public List<MessageListenerContainerInitializer> getListenerContainerInitializers() {
        Map<String, MessageListenerContainerInitializer> listenerContainerInitializers = applicationContext.getBeansOfType(MessageListenerContainerInitializer.class, false, false);
        return new ArrayList<>(listenerContainerInitializers.values());
    }
}
