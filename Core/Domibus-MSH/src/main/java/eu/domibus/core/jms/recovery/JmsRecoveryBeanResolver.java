package eu.domibus.core.jms.recovery;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.jms.DomibusJMSException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.environment.DomibusEnvironmentUtil;
import jakarta.jms.Queue;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.jms.core.JmsOperations;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Resolves singleton Queue and sender bean references without persisting provider objects or changing the original sender.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component
public class JmsRecoveryBeanResolver {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsRecoveryBeanResolver.class);

    private final ApplicationContext applicationContext;

    private final JmsTemplate jmsTemplate;

    private final boolean physicalNamesSupported;

    // Weak keys use object identity, keeping equal Queue objects distinct without retaining removed plugin objects.
    // Only singleton matches are cached; each hit is checked against the current Spring registration.
    private final Cache<Object, String> singletonBeanNameCache = CacheBuilder.newBuilder().weakKeys().build();

    public JmsRecoveryBeanResolver(ApplicationContext applicationContext, Environment environment,
                                   @Lazy @Qualifier("jmsSender") JmsTemplate jmsTemplate) {
        this.applicationContext = applicationContext;
        this.jmsTemplate = jmsTemplate;
        this.physicalNamesSupported = DomibusEnvironmentUtil.INSTANCE.isTomcat(environment);
    }

    /** Returns the registered singleton Queue bean name, or null on Tomcat when none matches. */
    public String findQueueBeanName(Queue destination) {
        String beanName = findBeanName(destination, Queue.class);
        if (beanName == null && !physicalNamesSupported) {
            throw new DomibusJMSException("JMS recovery requires a configured singleton Queue bean on this server");
        }
        if (LOG.isTraceEnabled()) {
            if (beanName == null) {
                LOG.trace("JMS recovery destination has no configured singleton Queue bean; physical queue names are supported on this server");
            } else {
                LOG.trace("Captured JMS recovery destination using configured Queue bean [{}]", beanName);
            }
        }
        return beanName;
    }

    public Queue resolveQueue(JmsMessageSnapshot snapshot) {
        if (snapshot.destinationBean() == null) {
            LOG.trace("JMS recovery will use String destination [{}]: no Queue bean was captured", snapshot.destination());
            return null;
        }
        Queue queue = resolveBean(snapshot.destinationBean(), Queue.class);
        LOG.trace("Resolved JMS recovery destination using configured Queue bean [{}]", snapshot.destinationBean());
        return queue;
    }

    public String findJmsOperationsBeanName(JmsOperations jmsOperations) {
        if (jmsOperations == null) {
            if (LOG.isTraceEnabled()) {
                LOG.trace("Capturing JMS recovery message with the default JMS sender");
            }
            return null;
        }
        validateJmsOperations(jmsOperations);
        String beanName = findBeanName(jmsOperations, JmsOperations.class);
        if (beanName == null) {
            throw new DomibusJMSException("JMS recovery requires a singleton Spring bean for the supplied JMS sender");
        }
        if (LOG.isTraceEnabled()) {
            LOG.trace("Captured JMS recovery sender using configured bean [{}]", beanName);
        }
        return beanName;
    }

    public JmsOperations resolveJmsOperations(String beanName) {
        JmsOperations jmsOperations = beanName == null ? jmsTemplate : resolveBean(beanName, JmsOperations.class);
        validateJmsOperations(jmsOperations);
        LOG.trace("Resolved JMS recovery sender using configured bean [{}]", beanName == null ? "jmsSender" : beanName);
        return jmsOperations;
    }

    private String findBeanName(Object bean, Class<?> beanType) {
        try {
            String cachedBeanName = findCachedBeanName(bean);
            if (cachedBeanName != null) {
                return cachedBeanName;
            }
            String[] beanNames = BeanFactoryUtils.beanNamesForTypeIncludingAncestors(applicationContext, beanType, false, false);
            Arrays.sort(beanNames);
            for (String beanName : beanNames) {
                if (applicationContext.isSingleton(beanName) && applicationContext.getBean(beanName) == bean) {
                    singletonBeanNameCache.put(bean, beanName);
                    return beanName;
                }
            }
            return null;
        } catch (BeansException failure) {
            throw new DomibusJMSException(DomibusCoreErrorCode.DOM_001,
                    "Could not resolve configured " + beanType.getSimpleName() + " beans for JMS recovery", failure);
        }
    }

    private String findCachedBeanName(Object bean) {
        String beanName = singletonBeanNameCache.getIfPresent(bean);
        if (beanName == null) {
            return null;
        }
        try {
            if (applicationContext.isSingleton(beanName) && applicationContext.getBean(beanName) == bean) {
                return beanName;
            }
        } catch (NoSuchBeanDefinitionException missingBean) {
            LOG.trace("Cached JMS recovery bean [{}] is no longer registered", beanName, missingBean);
        }
        singletonBeanNameCache.invalidate(bean);
        LOG.debug("Discarded stale JMS recovery bean reference [{}]; resolving the current registration", beanName);
        return null;
    }

    private <T> T resolveBean(String beanName, Class<T> beanType) {
        try {
            if (!applicationContext.isSingleton(beanName)) {
                throw new DomibusJMSException("JMS recovery " + beanType.getSimpleName() + " bean must be a singleton: " + beanName);
            }
            return applicationContext.getBean(beanName, beanType);
        } catch (BeansException failure) {
            throw new DomibusJMSException(DomibusCoreErrorCode.DOM_001,
                    "JMS recovery " + beanType.getSimpleName() + " bean is unavailable: " + beanName, failure);
        }
    }

    private void validateJmsOperations(JmsOperations jmsOperations) {
        if (!(jmsOperations instanceof JmsTemplate jmsTemplate)
                || !jmsTemplate.isSessionTransacted() || jmsTemplate.getConnectionFactory() == null) {
            throw new DomibusJMSException("JMS recovery requires a transacted JmsTemplate with a configured connection factory");
        }
    }
}
