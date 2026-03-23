package eu.domibus.core.plugin;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.BackendConnector;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.stereotype.Component;

/**
 * Registers a default {@link MockBackendConnector} bean when no other {@link BackendConnector} bean is present
 * in the Spring context. This prevents startup failure with {@code NoSuchBeanDefinitionException} when
 * Domibus is deployed without any plugin.
 *
 * @author Domibus
 * @since 5.1
 */
@Component
public class DefaultBackendConnectorRegistrar implements BeanDefinitionRegistryPostProcessor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DefaultBackendConnectorRegistrar.class);

    @Override
    public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) throws BeansException {
        if (!(registry instanceof ConfigurableListableBeanFactory)) {
            LOG.warn("Cannot check for BackendConnector beans: registry is not a ConfigurableListableBeanFactory");
            return;
        }
        final String[] backendConnectorNames = ((ConfigurableListableBeanFactory) registry)
                .getBeanNamesForType(BackendConnector.class, true, false);
        if (backendConnectorNames.length == 0) {
            LOG.warn("No BackendConnector beans found. Registering a default mock backend connector [{}]",
                    MockBackendConnector.MOCK_BACKEND_CONNECTOR_NAME);
            registry.registerBeanDefinition(MockBackendConnector.MOCK_BACKEND_CONNECTOR_NAME,
                    new RootBeanDefinition(MockBackendConnector.class));
        }
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        // nothing to do
    }
}
