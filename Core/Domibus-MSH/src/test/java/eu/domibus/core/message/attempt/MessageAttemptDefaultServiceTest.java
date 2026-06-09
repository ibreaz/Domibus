package eu.domibus.core.message.attempt;

import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.converter.MessageCoreMapper;
import eu.domibus.core.message.UserMessageDao;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class MessageAttemptDefaultServiceTest {

    @InjectMocks
    MessageAttemptDefaultService messageAttemptDefaultService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    MessageAttemptDao messageAttemptDao;

    @Mock
    MessageCoreMapper messageCoreConverter;

    @Mock
    UserMessageDao userMessageDao;

    @Test
    @Disabled("EDELIVERY-16821")
    void testGetAttemptsHistory() {
        final String messageId = "1";
        List<MessageAttemptEntity> entities = new ArrayList<>();
        when(messageAttemptDao.findByMessageId(messageId, MSHRole.SENDING)).thenReturn(entities);

        messageAttemptDefaultService.getAttemptsHistory(messageId);
        verify(messageCoreConverter).messageAttemptEntityListToMessageAttemptList(entities);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    void testCreate(@Mock final MessageAttemptEntity entity, @Mock final MessageAttempt attempt) {

        when(messageAttemptDefaultService.isMessageAttemptAuditDisabled()).thenReturn(false);

        when(messageCoreConverter.messageAttemptToMessageAttemptEntity(attempt)).thenReturn(entity);

        messageAttemptDefaultService.create(attempt);
        verify(messageAttemptDao).create(entity);
    }
}
