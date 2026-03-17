package eu.domibus.web.rest.ro;

import eu.domibus.api.jms.BrokerMessage;

import java.util.List;

/**
 * Created by musatmi on 15/05/2017.
 */
public class MessagesResponseRO {

    private List<BrokerMessage> messages;

    public List<BrokerMessage> getMessages() {
        return messages;
    }

    public void setMessages(List<BrokerMessage> messages) {
        this.messages = messages;
    }
}
