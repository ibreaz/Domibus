package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.core.message.UserMessageDao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageGroupDefaultServiceTest {

    @Mock
    protected MessageGroupDao messageGroupDao;

    @Mock
    protected UserMessageDao userMessageDao;

    @InjectMocks
    MessageGroupDefaultService messageGroupDefaultService;


    @Test
    public void setSourceMessageId(@Mock final MessageGroupEntity messageGroupEntity) {
        String sourceMessageId = "123";
        String groupId = sourceMessageId;
        when(messageGroupDao.findByGroupId(groupId)).thenReturn(messageGroupEntity);

        messageGroupDefaultService.setSourceMessageId(sourceMessageId, groupId);
//            messageGroupEntity.setSourceMessageId(sourceMessageId);
        verify(messageGroupDao).update(messageGroupEntity);


    }
}
