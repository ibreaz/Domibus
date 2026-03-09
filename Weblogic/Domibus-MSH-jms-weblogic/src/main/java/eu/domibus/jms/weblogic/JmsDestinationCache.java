package eu.domibus.jms.weblogic;

import eu.domibus.common.DomibusCacheConstants;
import org.springframework.cache.annotation.Cacheable;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.jms.Destination;
import javax.naming.InitialContext;
import javax.naming.NamingException;

@Component
public class JmsDestinationCache {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JmsDestinationCache.class);

    @Cacheable(cacheManager = DomibusCacheConstants.CACHE_MANAGER, value = "jmsDestinations")
    public Destination getByJndiName(final String destinationJndi) throws NamingException {
        LOG.info("Looking up destination [{}]", destinationJndi);
        return InitialContext.doLookup(destinationJndi);
    }

}
