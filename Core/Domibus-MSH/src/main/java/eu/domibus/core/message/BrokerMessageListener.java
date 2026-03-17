package eu.domibus.core.message;

import eu.domibus.api.jms.BrokerMessage;

/**
 * Contract for internal async listeners that consume transport-neutral broker messages.
 */
public interface BrokerMessageListener {

    void onMessage(BrokerMessage message);
}
