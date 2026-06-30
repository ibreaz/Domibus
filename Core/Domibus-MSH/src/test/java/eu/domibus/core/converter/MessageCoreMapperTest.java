package eu.domibus.core.converter;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.core.message.attempt.MessageAttemptEntity;
import eu.domibus.web.rest.ro.MessageLogRO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author François Gautier
 * @since 5.0
 */
public class MessageCoreMapperTest extends AbstractMapperTest {

    @Autowired
    private MessageCoreMapper messageCoreMapper;

    @Test
    public void convertMessageAttempt() {
        MessageAttempt toConvert = (MessageAttempt) objectService.createInstance(MessageAttempt.class);
        final MessageAttemptEntity converted = messageCoreMapper.messageAttemptToMessageAttemptEntity(toConvert);
        final MessageAttempt convertedBack = messageCoreMapper.messageAttemptEntityToMessageAttempt(converted);

        convertedBack.setUserMessageEntityId(toConvert.getUserMessageEntityId());
        objectService.assertObjects(convertedBack, toConvert);
    }

    @Test
    public void convertMessageLog() {
        MessageLogRO toConvert = (MessageLogRO) objectService.createInstance(MessageLogRO.class);
        final MessageLogInfo converted = messageCoreMapper.messageLogROToMessageLogInfo(toConvert);
        final MessageLogRO convertedBack = messageCoreMapper.messageLogInfoToMessageLogRO(converted);
        convertedBack.setCanDownloadMessage(toConvert.getCanDownloadMessage());
        convertedBack.setCanDownloadEnvelope(toConvert.getCanDownloadEnvelope());
        objectService.assertObjects(convertedBack, toConvert);
    }

}
