package eu.domibus.plugin;

import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.plugin.transformer.MessageRetrievalTransformer;
import eu.domibus.plugin.transformer.MessageSubmissionTransformer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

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
    public void testValidateSubmissionPayloadIds_Safe() throws MessagingProcessingException {
        Submission submission = new Submission();
        submission.addPayload("cid:safe", null);

        abstractBackendConnector.validateSubmissionPayloadIds(submission);
    }

    @Test
    public void testValidateSubmissionPayloadIds_UnsafeSlash() {
        Submission submission = new Submission();
        submission.addPayload("cid:unsafe/path", null);

        Assertions.assertThrows(MessagingProcessingException.class, () -> {
            abstractBackendConnector.validateSubmissionPayloadIds(submission);
        });
    }

    @Test
    public void testValidateSubmissionPayloadIds_UnsafeBackslash() {
        Submission submission = new Submission();
        submission.addPayload("cid:unsafe\\path", null);

        Assertions.assertThrows(MessagingProcessingException.class, () -> {
            abstractBackendConnector.validateSubmissionPayloadIds(submission);
        });
    }

    @Test
    public void testValidateSubmissionPayloadIds_DoubleDots() {
        Submission submission = new Submission();
        submission.addPayload("cid:..", null);

        Assertions.assertThrows(MessagingProcessingException.class, () -> {
            abstractBackendConnector.validateSubmissionPayloadIds(submission);
        });
    }

    @Test
    public void testValidateSubmissionPayloadIds_TraversedPath() {
        Submission submission = new Submission();
        submission.addPayload("../../etc/passwd", null);

        Assertions.assertThrows(MessagingProcessingException.class, () -> {
            abstractBackendConnector.validateSubmissionPayloadIds(submission);
        });
    }

    @Test
    public void testSubmitMessage_UnsafePayloadId() {
        AbstractBackendConnector<String, String> connector = new AbstractBackendConnector<String, String>("test") {
            @Override
            public MessageSubmissionTransformer<String> getMessageSubmissionTransformer() {
                return messageData -> {
                    Submission submission = new Submission();
                    submission.addPayload("cid:unsafe/path", null);
                    return submission;
                };
            }

            @Override
            public MessageRetrievalTransformer<String> getMessageRetrievalTransformer() {
                return null;
            }
        };

        Assertions.assertThrows(MessagingProcessingException.class, () -> {
            connector.submitMessage("test message");
        });
    }
}
