package eu.domibus.ext.delegate.services.util;

import eu.domibus.ext.exceptions.MessageExtException;
import eu.domibus.ext.services.MessageIdExtService;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.lang.reflect.Method;

/**
 * Delegate exposing Domibus internal message id generator via EXT API.
 *
 * @author GitHub Copilot
 * @since 5.2
 */
@Service
public class MessageIdExtServiceDelegate implements MessageIdExtService {

    private static final String MESSAGE_ID_GENERATOR_BEAN = "messageIdGenerator";

    private final ApplicationContext applicationContext;

    public MessageIdExtServiceDelegate(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Override
    public String generateMessageId() {
        try {
            Object messageIdGeneratorBean = applicationContext.getBean(MESSAGE_ID_GENERATOR_BEAN);
            Method generateMessageIdMethod = messageIdGeneratorBean.getClass().getMethod("generateMessageId");
            return (String) generateMessageIdMethod.invoke(messageIdGeneratorBean);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            throw new MessageExtException("Unable to delegate message ID generation to Domibus core bean [messageIdGenerator]", ex);
        }
    }
}
