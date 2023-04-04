package eu.domibus.jms.weblogic;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.jms.connection.CachingConnectionFactory;
import weblogic.jms.extensions.WLConnection;

import javax.jms.Connection;
import javax.jms.JMSException;

/**
 * A custom JSM connection factory that enabled automatic failover for JSM message consumers on Weblogic servers.
 *
 * @author Sebastian-Ion TINCU
 * @since 5.1
 */
public class DomibusCachingConnectionFactory extends CachingConnectionFactory {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusCachingConnectionFactory.class);

    @Override
    protected void prepareConnection(Connection connection) throws JMSException {
        super.prepareConnection(connection);

        if (!(connection instanceof WLConnection)) {
            LOG.warn("Cannot enable automatic failover for JMS message consumers: expecting \"weblogic.jms.extensions.WLConnection\" Weblogic JMS connection type but received [{}] connection instead", connection);
            return;
        }

        LOG.info("Enable automatic failover for MessageConsumer objects by default");
        ((WLConnection)connection).setReconnectPolicy("all");
    }
}
