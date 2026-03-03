package eu.domibus.jms.weblogic;

import eu.domibus.common.DomibusCacheConstants;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

import javax.jms.Destination;
import javax.naming.InitialContext;
import javax.naming.NamingException;

@Component
public class JmsDestinationCache {

    private static final DomibusLogger LOGGER = DomibusLoggerFactory.getLogger(JmsDestinationCache.class);

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = "jmsDestinations")
    public Destination getByJndiName(final String destinationJndi) throws NamingException {
        LOGGER.info("Looking up destination '{}'", destinationJndi);
        return InitialContext.doLookup(destinationJndi);
    }

}
