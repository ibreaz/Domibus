package eu.domibus.jms.spi;

import javax.jms.Destination;

/**
 *
 *
 * @author Ion Perpegel
 * @since 5.0.9
 */
public interface JMSDestinationHolder<T extends Destination>  {

    T getQueue();

}
