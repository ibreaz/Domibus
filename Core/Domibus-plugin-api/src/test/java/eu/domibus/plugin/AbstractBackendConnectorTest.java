package eu.domibus.plugin;

import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.plugin.transformer.MessageRetrievalTransformer;
import eu.domibus.plugin.transformer.MessageSubmissionTransformer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

/**
 * @author idragusa
 * @since 5.2.1
 */
public class AbstractBackendConnectorTest {

    AbstractBackendConnector<String, String> abstractBackendConnector = new AbstractBackendConnector<String, String>("test") {
        @Override
        public MessageSubmissionTransformer<String> getMessageSubmissionTransformer() {
            return null;
        }

        @Override
        public MessageRetrievalTransformer<String> getMessageRetrievalTransformer() {
            return null;
        }
    };

    @Test
    public void testGetName() {
        Assertions.assertEquals("test", abstractBackendConnector.getName());
    }
}
