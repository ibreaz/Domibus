package eu.domibus.core.jms;

import eu.domibus.api.multitenancy.DomainMessageListenerContainer;
import eu.domibus.core.shutdown.DomibusShutdownResources;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.jms.config.JmsListenerEndpointRegistry;
import org.springframework.jms.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static eu.domibus.core.clustering.ControllerListenerConfiguration.CONTROLLER_LISTENER;

/** Adds operational names to the same container snapshot used by graceful shutdown. */
@Component
class JmsListenerInventory implements BeanPostProcessor {
    record Listener(MessageListenerContainer container, String name, String domain, boolean controller) { }

    private record Product(WeakReference<FactoryBean<?>> factory, WeakReference<Object> bean) { }

    private final ConfigurableListableBeanFactory beans;
    private final Map<String, Product> factoryProducts = new ConcurrentHashMap<>();

    JmsListenerInventory(ApplicationContext context) {
        beans = (ConfigurableListableBeanFactory) context.getAutowireCapableBeanFactory();
    }

    // Spring exposes a FactoryBean as a raw singleton, but its cached product has no public read-only lookup.
    // Observe matching products when Spring creates them; never ask a factory to create one during a snapshot.
    @Override
    public Object postProcessAfterInitialization(Object bean, String name) {
        if (isListenerSource(bean) && beans.containsSingleton(name)
                && beans.getSingleton(name) instanceof FactoryBean<?> factory && factory.isSingleton()) {
            factoryProducts.put(name, new Product(new WeakReference<>(factory), new WeakReference<>(bean)));
        }
        return bean;
    }

    private static boolean isListenerSource(Object bean) {
        return bean instanceof MessageListenerContainer || bean instanceof JmsListenerEndpointRegistry
                || bean instanceof MessageListenerContainerInitializer;
    }

    private StaticListableBeanFactory existingSources() {
        StaticListableBeanFactory sources = new StaticListableBeanFactory();
        beans.getBeanNamesIterator().forEachRemaining(name -> {
            if (!beans.containsSingleton(name)) {
                return; // Ignore lazy definitions, prototypes and singletons still being created.
            }
            Object bean = beans.getSingleton(name);
            if (bean instanceof FactoryBean<?>) {
                Product product = factoryProducts.get(name);
                bean = product != null && product.factory().get() == bean ? product.bean().get() : null;
            }
            if (isListenerSource(bean)) {
                sources.addBean(name, bean);
            }
        });
        return sources;
    }

    List<Listener> snapshot() {
        StaticListableBeanFactory sources = existingSources();
        DomibusShutdownResources resources = new DomibusShutdownResources(sources);
        List<MessageListenerContainer> containers = resources.getListenerContainersForShutdown();
        Map<MessageListenerContainer, Listener> labels = new IdentityHashMap<>();
        for (JmsListenerEndpointRegistry registry : sources.getBeansOfType(JmsListenerEndpointRegistry.class, false, false).values()) {
            for (String id : registry.getListenerContainerIds()) {
                MessageListenerContainer container = registry.getListenerContainer(id);
                labels.put(container, new Listener(container, id, null, false));
            }
        }
        for (MessageListenerContainerInitializer initializer : resources.getListenerContainerInitializers()) {
            for (DomainMessageListenerContainer domainListener : initializer.getDomainListenerContainers()) {
                MessageListenerContainer container = domainListener.get();
                labels.put(container, new Listener(container, domainListener.getName(), domainListener.getDomain().getCode(), false));
            }
        }
        sources.getBeansOfType(MessageListenerContainer.class, false, false).forEach((name, container) -> {
            if (CONTROLLER_LISTENER.equals(name) || !labels.containsKey(container)) {
                labels.put(container, new Listener(container, name, null, CONTROLLER_LISTENER.equals(name)));
            }
        });

        List<Listener> result = new ArrayList<>(containers.size());
        for (MessageListenerContainer container : containers) {
            Listener label = labels.get(container);
            result.add(label != null ? label : new Listener(container, container.getClass().getName(), null, false));
        }
        return result;
    }
}
