package eu.domibus.core.message.signal;

import com.google.common.collect.ImmutableMap;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.core.message.MessageLogInfoFilterTest;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.dictionary.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.mockito.Mockito.*;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SignalMessageLogInfoFilterTest {

    @Mock
    ServiceDao serviceDao;

    @Mock
    PartyIdDao partyIdDao;

    @Mock
    private MessageStatusDao messageStatusDao;

    @Mock
    private MshRoleDao mshRoleDao;

    @Mock
    private NotificationStatusDao notificationStatusDao;

    @Mock
    private ActionDao actionDao;

    public static final String QUERY = "select new eu.domibus.api.message.MessageLogInfo(log.entityId,signal.signalMessageId,log.messageStatus.entityId,log.mshRole.entityId,log.deleted,log.received,'',message.partyInfo.from.fromPartyId.entityId,message.partyInfo.from.fromRole.entityId,message.partyInfo.to.toPartyId.entityId,message.partyInfo.to.toRole.entityId,'','',signal.refToMessageId,message.testMessage,log.modificationTime) from SignalMessageLog log join log.signalMessage signal join signal.userMessage message left join message.messageProperties propsFrom left join message.messageProperties propsTo where propsFrom.name = 'originalSender' and propsTo.name = 'finalRecipient'  and message.partyInfo.from.fromPartyId IN :fromPartyId and propsFrom.value = :originalSender and log.received <= :receivedTo and signal.signalMessageId = :messageId and signal.refToMessageId = :refToMessageId and log.received = :received and propsTo.value = :finalRecipient and log.messageStatus = :messageStatus and log.deleted = :deleted and log.received >= :receivedFrom and message.partyInfo.to.toPartyId IN :toPartyId and log.mshRole = :mshRole";

    @InjectMocks
    SignalMessageLogInfoFilter signalMessageLogInfoFilter;

    @Mock
    TsidUtil tsidUtil;

    private static HashMap<String, Object> filters = new HashMap<>();

    @BeforeAll
    public static void before() {
        filters = MessageLogInfoFilterTest.returnFilters();
    }

    @Test
    public void createSignalMessageLogInfoFilter() {
        String query = signalMessageLogInfoFilter.getFilterMessageLogQuery("column", true, filters, Collections.emptyList());

        Assertions.assertEquals(QUERY, query);
    }

    @Test
    public void testGetHQLKeyConversationId() {
        Assertions.assertEquals("", signalMessageLogInfoFilter.getHQLKey("conversationId"));
    }

    @Test
    public void testGetHQLKeyMessageId() {
        Assertions.assertEquals("signal.signalMessageId", signalMessageLogInfoFilter.getHQLKey("messageId"));
    }

    @Test
    public void testFilterQuery() {
        StringBuilder resultQuery = signalMessageLogInfoFilter.filterQuery("select * from table where column = ''", "messageId", true, filters);
        String resultQueryString = resultQuery.toString();

        Assertions.assertFalse(resultQueryString.contains("log.notificationStatus.status = :notificationStatus"));
        Assertions.assertTrue(resultQueryString.contains("message.partyInfo.from.fromPartyId IN :fromPartyId"));
        Assertions.assertFalse(resultQueryString.contains("log.sendAttemptsMax = :sendAttemptsMax"));
        Assertions.assertTrue(resultQueryString.contains("propsFrom.value = :originalSender"));
        Assertions.assertTrue(resultQueryString.contains("log.received <= :receivedTo"));
        Assertions.assertTrue(resultQueryString.contains("signal.signalMessageId = :messageId"));
        Assertions.assertTrue(resultQueryString.contains("signal.refToMessageId = :refToMessageId"));
        Assertions.assertTrue(resultQueryString.contains("log.received = :received"));
        Assertions.assertFalse(resultQueryString.contains("log.sendAttempts = :sendAttempts"));
        Assertions.assertTrue(resultQueryString.contains("propsTo.value = :finalRecipient"));
        Assertions.assertFalse(resultQueryString.contains("log.nextAttempt = :nextAttempt"));
        Assertions.assertTrue(resultQueryString.contains("log.messageStatus = :messageStatus"));
        Assertions.assertTrue(resultQueryString.contains("log.deleted = :deleted"));
        Assertions.assertTrue(resultQueryString.contains("log.received >= :receivedFrom"));
        Assertions.assertTrue(resultQueryString.contains("message.partyInfo.to.toPartyId IN :toPartyId"));
        Assertions.assertTrue(resultQueryString.contains("log.mshRole = :mshRole"));
        Assertions.assertTrue(resultQueryString.contains("order by signal.signalMessageId asc"));

        Assertions.assertFalse(resultQueryString.contains("conversationId"));
        Assertions.assertFalse(resultQueryString.contains("message.collaborationInfo.conversationId"));
    }

    @Test
    public void testCountMessageLogQuery() {
        Map<String, Object> filters = ImmutableMap.of(
                "messageId", "111",
                "fromPartyId", "222",
                "action", "action1",
                "serviceValue", "serviceValue1",
                "originalSender", "333");
        String messageTable = "join log.signalMessage signal join signal.userMessage message";
        String propsCriteria = "and propsFrom.name = 'originalSender' ";

        String result = signalMessageLogInfoFilter.getCountMessageLogQuery(filters);

        Assertions.assertTrue(result.contains(signalMessageLogInfoFilter.getMainTable()));
        Assertions.assertTrue(result.contains(messageTable));

        Assertions.assertTrue(result.contains("left join message.messageProperties propsFrom"));
        Assertions.assertTrue(result.contains("propsFrom.name = 'originalSender'"));

        Assertions.assertFalse(result.contains("left join message.messageProperties propsTo"));
        Assertions.assertFalse(result.contains("left join message.partyInfo.from.fromPartyId"));

        Assertions.assertTrue(result.contains("message.partyInfo.from.fromPartyId IN :fromPartyId"));
        Assertions.assertFalse(result.contains("message.partyInfo.to.toPartyId IN :toPartyId"));

        Assertions.assertTrue(result.contains("message.action = :action"));
        Assertions.assertTrue(result.contains("message.service IN :serviceValue"));
        Assertions.assertTrue(result.contains(signalMessageLogInfoFilter.getMainTable()));
        Assertions.assertTrue(result.contains(messageTable));
        Assertions.assertTrue(result.contains(propsCriteria));
    }
}
