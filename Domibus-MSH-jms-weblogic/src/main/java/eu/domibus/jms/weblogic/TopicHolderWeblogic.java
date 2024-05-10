package eu.domibus.jms.weblogic;

import eu.domibus.jms.spi.JMSTopicHolder;

import javax.jms.Topic;

/**
 * @author Ion Perpegel
 * @since 5.0.9
 */
public class TopicHolderWeblogic extends DestinationHolderWeblogic<Topic> implements JMSTopicHolder {

    public TopicHolderWeblogic(String jndiName) {
        super(jndiName, Topic.class);
    }

}
