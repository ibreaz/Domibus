package eu.domibus.core.message;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.web.rest.ro.MessageLogResultRO;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_UI_MESSAGE_LOGS_COUNT_LIMIT;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.2.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessagesLogServiceHelperImplTest {

    @InjectMocks
    MessagesLogServiceHelperImpl messagesLogServiceHelper;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Test
    public void calculateNumberOfMessages_NotEstimated(@Mock MessageLogDaoBase dao) {
        long count = 100;
        MessageLogResultRO resultRO = new MessageLogResultRO();
        HashMap<String, Object> filters = new HashMap<>();
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_UI_MESSAGE_LOGS_COUNT_LIMIT)).thenReturn(0);
        when(dao.countEntries(filters)).thenReturn(count);

        long result = messagesLogServiceHelper.calculateNumberOfMessages(dao, filters, resultRO);
        verify(dao, never()).hasMoreEntriesThan(eq(filters), anyInt());

        Assertions.assertEquals(count, result);
        Assertions.assertEquals(count, (long) resultRO.getCount());
        Assertions.assertEquals(false, resultRO.isEstimatedCount());
    }

    @Test
    public void calculateNumberOfMessages_Estimated(@Mock MessageLogDaoBase dao) {
        long count = 1000;
        int limit = 100;
        MessageLogResultRO resultRO = new MessageLogResultRO();
        HashMap<String, Object> filters = new HashMap<>();
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_UI_MESSAGE_LOGS_COUNT_LIMIT)).thenReturn(limit);
        when(dao.hasMoreEntriesThan(eq(filters), anyInt())).thenReturn(true);

        long result = messagesLogServiceHelper.calculateNumberOfMessages(dao, filters, resultRO);
        verify(dao, never()).countEntries(filters);

        Assertions.assertEquals(limit, result);
        Assertions.assertEquals(limit, (long) resultRO.getCount());
        Assertions.assertEquals(true, resultRO.isEstimatedCount());
    }
}
