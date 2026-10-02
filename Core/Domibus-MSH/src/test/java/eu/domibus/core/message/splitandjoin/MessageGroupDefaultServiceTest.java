package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.message.UserMessageDao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.mock;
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

    @Mock
    protected UserMessageService userMessageService;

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

    @Test
    void incrementSentFragments() {
        String groupId = "123";
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        when(messageGroupDao.incrementSentFragments(groupId)).thenReturn(messageGroupEntity);

        messageGroupDefaultService.incrementSentFragments(groupId);

        verify(messageGroupDao).incrementSentFragments(groupId);
    }

    @Test
    void incrementReceivedFragments() {
        String groupId = "123";
        String backendName = "mybackend";
        MessageGroupEntity messageGroupEntity = mock(MessageGroupEntity.class);
        when(messageGroupEntity.getGroupId()).thenReturn(groupId);
        when(messageGroupDao.incrementReceivedFragments(groupId)).thenReturn(messageGroupEntity);
        when(messageGroupEntity.getReceivedFragments()).thenReturn(2L);
        when(messageGroupEntity.getFragmentCount()).thenReturn(2L);

        messageGroupDefaultService.incrementReceivedFragments(groupId, backendName);

        verify(messageGroupDao).incrementReceivedFragments(groupId);
        verify(userMessageService).scheduleSourceMessageRejoinFile(groupId, backendName);
    }
}
