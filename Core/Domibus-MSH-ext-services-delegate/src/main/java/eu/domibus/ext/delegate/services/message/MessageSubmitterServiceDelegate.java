package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.security.OutOfScopeMessageAccessException;
import eu.domibus.ext.exceptions.OutOfScopeMessageAccessExtException;
import eu.domibus.ext.services.MessageSubmitterExtService;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import org.springframework.stereotype.Service;

@Service
public class MessageSubmitterServiceDelegate implements MessageSubmitterExtService {

    private final MessageSubmitter messageSubmitter;

    public MessageSubmitterServiceDelegate(MessageSubmitter messageSubmitter) {
        this.messageSubmitter = messageSubmitter;
    }

    @Override
    @Deprecated(since = "5.2")
    public String submit(Submission messageData, String submitterName) throws MessagingProcessingException {
        try {
            return messageSubmitter.submit(messageData, submitterName);
        } catch (OutOfScopeMessageAccessException e) {
            throw new OutOfScopeMessageAccessExtException(e.getMessage(), e);
        }
    }

    @Override
    public MessageSubmitResult submitMessage(Submission messageData, String submitterName) throws MessagingProcessingException {
        try {
            return messageSubmitter.submitMessage(messageData, submitterName);
        } catch (OutOfScopeMessageAccessException e) {
            throw new OutOfScopeMessageAccessExtException(e.getMessage(), e);
        }
    }
}
