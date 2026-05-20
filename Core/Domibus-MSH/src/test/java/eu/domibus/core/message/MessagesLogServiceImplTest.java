package eu.domibus.core.message;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.model.MessageType;
import eu.domibus.core.converter.MessageCoreMapper;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.web.rest.ro.MessageLogRO;
import eu.domibus.web.rest.ro.MessageLogResultRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessagesLogServiceImplTest {

    @InjectMocks
    private MessagesLogServiceImpl messagesLogServiceImpl;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private SignalMessageLogDao signalMessageLogDao;

    @Mock
    private MessageCoreMapper messageCoreConverter;

    @Mock
    MessagesLogServiceHelper messagesLogServiceHelper;

    @Mock
    NonRepudiationService nonRepudiationService;

    @Mock
    MessageLogDictionaryDataService messageLogDictionaryDataService;

    @Test
    public void countAndFilter1() {
        int from = 1, max = 20;
        String column = "col1";
        boolean asc = true;
        HashMap<String, Object> filters = new HashMap<>();
        long numberOfUserMessageLogs = 1;
        MessageLogInfo item1 = new MessageLogInfo();
        List<MessageLogInfo> resultList = Arrays.asList(item1);
        MessageLogResultRO resultRo = new MessageLogResultRO();
        when(messagesLogServiceHelper.calculateNumberOfMessages(any(MessageLogDaoBase.class), eq(filters), any(MessageLogResultRO.class))).thenReturn(numberOfUserMessageLogs);
        when(userMessageLogDao.findAllInfoPaged(from, max, column, asc, filters, Collections.emptyList())).thenReturn(resultList);

        List<MessageLogInfo> res = messagesLogServiceImpl.countAndFilter(userMessageLogDao, from, max, column, asc, filters, Collections.emptyList(), resultRo);
        verify(userMessageLogDao).findAllInfoPaged(from, max, column, asc, filters, Collections.emptyList());

        Assertions.assertEquals(numberOfUserMessageLogs, res.size());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void countAndFindPagedTest2() {
        int from = 2, max = 30;
        String column = "col1";
        boolean asc = true;
        MessageType messageType = MessageType.SIGNAL_MESSAGE;
        HashMap<String, Object> filters = new HashMap<>();
        MessageLogInfo item1 = new MessageLogInfo();
        List<MessageLogInfo> resultList = Arrays.asList(item1);
        when(messagesLogServiceImpl.countAndFilter(any(MessageLogDao.class), eq(from), eq(max), eq(column), eq(asc), eq(filters), isNull(), any(MessageLogResultRO.class))).thenReturn(resultList);

        MessageLogResultRO res = messagesLogServiceImpl.countAndFindPaged(messageType, from, max, column, asc, filters, Collections.emptyList());
        verify(messagesLogServiceImpl).getMessageLogDao(messageType);

        Assertions.assertEquals(resultList.size(), res.getMessageLogEntries().size());
    }

    @Test
    public void findMessages_withForwardCursorAndDescendingSort_shouldThrow() {
        RequestValidationException ex = Assertions.assertThrows(RequestValidationException.class,
                () -> messagesLogServiceImpl.findMessages(
                        MessageType.USER_MESSAGE,
                        100L,
                        10,
                        Collections.emptyMap(),
                        Collections.emptyList(),
                        "entityId",
                        false));

        Assertions.assertTrue(ex.getMessage().contains("cursor direction [forward]"));

        new Verifications() {{
            userMessageLogDao.findAllInfoPaged(anyInt, anyInt, (String) any, anyBoolean, (java.util.Map<String, Object>) any, (java.util.List<String>) any);
            times = 0;
        }};
    }

    @Test
    public void findMessagesBefore_withBackwardCursorAndAscendingSort_shouldThrow() {
        RequestValidationException ex = Assertions.assertThrows(RequestValidationException.class,
                () -> messagesLogServiceImpl.findMessagesBefore(
                        MessageType.USER_MESSAGE,
                        100L,
                        10,
                        Collections.emptyMap(),
                        Collections.emptyList(),
                        "entityId",
                        true));

        Assertions.assertTrue(ex.getMessage().contains("cursor direction [backward]"));

        new Verifications() {{
            userMessageLogDao.findAllInfoPaged(anyInt, anyInt, (String) any, anyBoolean, (java.util.Map<String, Object>) any, (java.util.List<String>) any);
            times = 0;
        }};
    }

}
