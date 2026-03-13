package eu.domibus.ext.delegate.services.util;

import eu.domibus.ext.exceptions.MessageExtException;
import eu.domibus.ext.services.MessageIdGeneratorExtService;
import eu.domibus.ext.services.MessageIdExtService;
import org.springframework.stereotype.Service;

/**
 * Delegate exposing Domibus internal message id generator via EXT API.
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class MessageIdExtServiceDelegate implements MessageIdExtService {

    private final MessageIdGeneratorExtService messageIdGeneratorExtService;

    public MessageIdExtServiceDelegate(MessageIdGeneratorExtService messageIdGeneratorExtService) {
        this.messageIdGeneratorExtService = messageIdGeneratorExtService;
    }

    @Override
    public String generateMessageId() {
        try {
            return messageIdGeneratorExtService.generateMessageId();
        } catch (RuntimeException ex) {
            throw new MessageExtException("Unable to delegate message ID generation to Domibus core bean [messageIdGenerator]", ex);
        }
    }
}
