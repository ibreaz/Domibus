package eu.domibus.core.message;

import com.google.common.collect.ImmutableMap;
import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.core.audit.model.Audit;
import eu.domibus.core.message.dictionary.*;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.*;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessageLogInfoFilterTest {

    @Spy
    @InjectMocks
    MessageLogInfoFilter messageLogInfoFilter = new TestMessageLogInfoFilter();

    /**
     * MessageLogInfoFilter is abstract; Mockito cannot instantiate it, so the tests run against a
     * minimal concrete subclass whose abstract members are stubbed per test.
     */
    static class TestMessageLogInfoFilter extends MessageLogInfoFilter {
        @Override
        public String getFilterMessageLogQuery(String column, boolean asc, Map<String, Object> filters, List<String> fields) {
            return null;
        }

        @Override
        protected String getBaseQueryBody() {
            return null;
        }

        @Override
        protected String getMainTable() {
            return null;
        }

        @Override
        protected String getMessageTable() {
            return null;
        }
    }

    @Mock
    TsidUtil tsidUtil;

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

    public static HashMap<String, Object> returnFilters() {
        HashMap<String, Object> filters = new HashMap<>();

        filters.put("conversationId", "CONVERSATIONID");
        filters.put("messageId", "MESSAGEID");
        filters.put("mshRole", "MSHROLE");
        filters.put("messageStatus", "MESSAGESTATUS");
        filters.put("notificationStatus", "NOTIFICATIONSTATUS");
        filters.put("deleted", "DELETED");
        filters.put("received", "RECEIVED");
        filters.put("sendAttempts", "SENDATTEMPTS");
        filters.put("sendAttemptsMax", "SENDATTEMPTSMAX");
        filters.put("nextAttempt", "NEXTATTEMPT");
        filters.put("fromPartyId", "FROMPARTYID");
        filters.put("toPartyId", "TOPARTYID");
        filters.put("refToMessageId", "REFTOMESSAGEID");
        filters.put("originalSender", "ORIGINALSENDER");
        filters.put("finalRecipient", "FINALRECIPIENT");
        filters.put("receivedFrom", new Date());
        filters.put("receivedTo", new Date());

        return filters;
    }


    @Test
    public void testGetHQLKeyMessageStatus() {
        Assertions.assertEquals("log.messageStatus", messageLogInfoFilter.getHQLKey("messageStatus"));
    }

    @Test
    public void testGetHQLKeyFromPartyId() {
        Assertions.assertEquals("message.partyInfo.from.fromPartyId", messageLogInfoFilter.getHQLKey("fromPartyId"));
    }

    @Test
    public void testGetHQLKeyToPartyId() {
        Assertions.assertEquals("message.partyInfo.to.toPartyId", messageLogInfoFilter.getHQLKey("toPartyId"));
    }
    @Test
    public void testGetHQLKeyOriginalSender() {
        Assertions.assertEquals("propsFrom.value", messageLogInfoFilter.getHQLKey("originalSender"));
    }
    @Test
    public void testGetHQLKeyFinalRecipient() {
        Assertions.assertEquals("propsTo.value", messageLogInfoFilter.getHQLKey("finalRecipient"));
    }

    @Test
    public void testGetHQLKeyDeleted() {
        Assertions.assertEquals("log.deleted", messageLogInfoFilter.getHQLKey("deleted"));
    }

    @Test
    public void testGetHQLKeyMshRole() {
        Assertions.assertEquals("log.mshRole", messageLogInfoFilter.getHQLKey("mshRole"));
    }

    @Test
    public void testFilterQueryDesc() {
        StringBuilder filterQuery = messageLogInfoFilter.filterQuery("select * from table where z = 1", "messageStatus", false, returnFilters());

        String filterQueryString = filterQuery.toString();
        Assertions.assertTrue(filterQueryString.contains("log.notificationStatus = :notificationStatus"));
        Assertions.assertTrue(filterQueryString.contains("message.partyInfo.from.fromPartyId IN :fromPartyId"));
        Assertions.assertTrue(filterQueryString.contains("log.sendAttemptsMax = :sendAttemptsMax"));
        Assertions.assertTrue(filterQueryString.contains("propsFrom.value = :originalSender"));
        Assertions.assertTrue(filterQueryString.contains("log.received <= :receivedTo"));
        Assertions.assertTrue(filterQueryString.contains("message.messageId = :messageId"));
        Assertions.assertTrue(filterQueryString.contains("message.refToMessageId = :refToMessageId"));
        Assertions.assertTrue(filterQueryString.contains("log.received = :received"));
        Assertions.assertTrue(filterQueryString.contains("log.sendAttempts = :sendAttempts"));
        Assertions.assertTrue(filterQueryString.contains("propsTo.value = :finalRecipient"));
        Assertions.assertTrue(filterQueryString.contains("log.nextAttempt = :nextAttempt"));
        Assertions.assertTrue(filterQueryString.contains("log.messageStatus = :messageStatus"));
        Assertions.assertTrue(filterQueryString.contains("log.deleted = :deleted"));
        Assertions.assertTrue(filterQueryString.contains("log.received >= :receivedFrom"));
        Assertions.assertTrue(filterQueryString.contains("message.partyInfo.to.toPartyId IN :toPartyId"));
        Assertions.assertTrue(filterQueryString.contains("log.mshRole = :mshRole"));

        Assertions.assertTrue(filterQueryString.contains("log.messageStatus desc"));
    }

    @Test
    public void testFilterQueryAsc() {
        StringBuilder filterQuery = messageLogInfoFilter.filterQuery("select * from table where z = 1", "messageStatus", true, returnFilters());

        String filterQueryString = filterQuery.toString();
        Assertions.assertTrue(filterQueryString.contains("log.notificationStatus = :notificationStatus"));
        Assertions.assertTrue(filterQueryString.contains("message.partyInfo.from.fromPartyId IN :fromPartyId"));
        Assertions.assertTrue(filterQueryString.contains("log.sendAttemptsMax = :sendAttemptsMax"));
        Assertions.assertTrue(filterQueryString.contains("propsFrom.value = :originalSender"));
        Assertions.assertTrue(filterQueryString.contains("log.received <= :receivedTo"));
        Assertions.assertTrue(filterQueryString.contains("message.messageId = :messageId"));
        Assertions.assertTrue(filterQueryString.contains("message.refToMessageId = :refToMessageId"));
        Assertions.assertTrue(filterQueryString.contains("log.received = :received"));
        Assertions.assertTrue(filterQueryString.contains("log.sendAttempts = :sendAttempts"));
        Assertions.assertTrue(filterQueryString.contains("propsTo.value = :finalRecipient"));
        Assertions.assertTrue(filterQueryString.contains("log.nextAttempt = :nextAttempt"));
        Assertions.assertTrue(filterQueryString.contains("log.messageStatus = :messageStatus"));
        Assertions.assertTrue(filterQueryString.contains("log.deleted = :deleted"));
        Assertions.assertTrue(filterQueryString.contains("log.received >= :receivedFrom"));
        Assertions.assertTrue(filterQueryString.contains("message.partyInfo.to.toPartyId IN :toPartyId"));
        Assertions.assertTrue(filterQueryString.contains("log.mshRole = :mshRole"));

        Assertions.assertTrue(filterQueryString.contains("log.messageStatus asc"));
    }

    @Test
    public void testFilterQueryWithStatusListUsesInOperator() {
        HashMap<String, Object> filters = returnFilters();
        filters.put("messageStatus", Arrays.asList("MESSAGESTATUS1", "MESSAGESTATUS2"));

        StringBuilder filterQuery = messageLogInfoFilter.filterQuery("select * from table where z = 1", "messageStatus", true, filters);

        Assertions.assertTrue(filterQuery.toString().contains("log.messageStatus IN :messageStatus"));
    }

    @Test
    public void testApplyParameters() {
        TypedQuery<MessageLogInfo> typedQuery = spy(TypedQuery.class);
        TypedQuery<MessageLogInfo> messageLogInfoTypedQuery = messageLogInfoFilter.applyParameters(typedQuery, returnFilters());
    }

    @Test
    public void getCountMessageLogQuery() {
        String result = messageLogInfoFilter.getCountMessageLogQuery(new HashMap<>());
        Assertions.assertTrue(result.contains("select count"));
    }

    @Test
    public void getMessageLogIdQuery() {
        doReturn(new HashMap<String, List<String>>()).when(messageLogInfoFilter).createFromMappings();
        String result = messageLogInfoFilter.getMessageLogIdQuery(new HashMap<>());
        Assertions.assertTrue(result.contains("select log.id"));
    }

    @Test
    public void getQuery() {
        String selectExpression = "selectExpression";
        String countQueryBody = "countQueryBody";
        StringBuilder resultQuery = new StringBuilder("resultQuery");
        HashMap<String, Object> filters = new HashMap<>();
        doReturn(countQueryBody).when(messageLogInfoFilter).getCountQueryBody(filters);
        doReturn(resultQuery).when(messageLogInfoFilter).filterQuery(selectExpression + countQueryBody, null, false, filters);

        String result = messageLogInfoFilter.getQuery(filters, selectExpression);
        Assertions.assertEquals(resultQuery.toString(), result);
    }

    @Test
    public void getCountQueryBody() {
        StringBuilder fromQuery = new StringBuilder("fromQuery");
        StringBuilder whereQuery = new StringBuilder("whereQuery");
        HashMap<String, Object> filters = new HashMap<>();
        doReturn(filters).when(messageLogInfoFilter).getNonEmptyParams(filters);
        doReturn(fromQuery).when(messageLogInfoFilter).createFromClause(filters);
        doReturn(whereQuery).when(messageLogInfoFilter).createWhereQuery(fromQuery);

        String result = messageLogInfoFilter.getCountQueryBody(new HashMap<>());
        Assertions.assertEquals("fromQuery where whereQuery", result);
    }

    @Test
    public void createFromClause_MainTableOnly() {
        Map<String, Object> filters = ImmutableMap.of(
                "messageStatus", "SEND_FAILURE",
                "mshRole", "AP Role",
                "messageType", "type1");

        String mainTable = "UserMessageLog log ";

        String messageTable = ", UserMessage message left join log.messageInfo info ";
        Map<String, List<String>> mappings = ImmutableMap.of(
                "message", Collections.singletonList(messageTable),
                "info", Collections.singletonList(messageTable));
        doReturn(mappings).when(messageLogInfoFilter).createFromMappings();
        doReturn(mainTable).when(messageLogInfoFilter).getMainTable();

        StringBuilder result = messageLogInfoFilter.createFromClause(filters);
        Assertions.assertTrue(result.toString().contains(mainTable));
        Assertions.assertFalse(result.toString().contains(messageTable));
    }

    @Test
    public void createFromClause_MessageTableDirectly() {
        Map<String, Object> filters = ImmutableMap.of(
                "messageId", "111",
                "refToMessageId", "222");

        String mainTable = "UserMessageLog log ";

        String messageTable = ", UserMessage message left join log.messageInfo info ";
        Map<String, List<String>> mappings = ImmutableMap.of(
                "message", Collections.singletonList(messageTable),
                "info", Collections.singletonList(messageTable));
        doReturn(mappings).when(messageLogInfoFilter).createFromMappings();
        doReturn(mainTable).when(messageLogInfoFilter).getMainTable();

        StringBuilder result = messageLogInfoFilter.createFromClause(filters);
        Assertions.assertTrue(result.toString().contains(mainTable));
        Assertions.assertTrue(result.toString().contains(messageTable));
    }

    @Test
    public void createFromClause_MessageTableNotDirectly() {
        Map<String, Object> filters = ImmutableMap.of(
                "messageId", "111",
                "fromPartyId", "222");

        String mainTable = "UserMessageLog log ";

        String messageTable = ", UserMessage message left join log.messageInfo info ";
        Map<String, List<String>> mappings = ImmutableMap.of(
                "message", Collections.singletonList(messageTable),
                "info", Collections.singletonList(messageTable),
                "partyFrom", Arrays.asList(messageTable));
        doReturn(mappings).when(messageLogInfoFilter).createFromMappings();
        doReturn(mainTable).when(messageLogInfoFilter).getMainTable();

        StringBuilder result = messageLogInfoFilter.createFromClause(filters);
        Assertions.assertTrue(result.toString().contains(mainTable));
        Assertions.assertTrue(result.toString().contains(messageTable));
    }

    @Test
    public void createWhereQuery_MainTableOnly() {
        StringBuilder fromQuery = new StringBuilder(" from UserMessageLog log ");

        String messageCriteria = "message.messageInfo = info ";
        Map<String, List<String>> mappings = ImmutableMap.of(
                "message", Collections.singletonList(messageCriteria),
                "propsFrom", Arrays.asList(messageCriteria, "and propsFrom.name = 'originalSender' "));
        doReturn(mappings).when(messageLogInfoFilter).createWhereMappings();

        StringBuilder result = messageLogInfoFilter.createWhereQuery(fromQuery);
        Assertions.assertTrue(StringUtils.isEmpty(result.toString()));
    }

    @Test
    public void createWhereQuery_MessageTableDirectly() {
        StringBuilder fromQuery = new StringBuilder(" from UserMessageLog log , UserMessage message left join log.messageInfo info ");

        String messageCriteria = "message.messageInfo = info ";
        Map<String, List<String>> mappings = ImmutableMap.of(
                "message", Collections.singletonList(messageCriteria),
                "propsFrom", Arrays.asList(messageCriteria, "and propsFrom.name = 'originalSender' "));
        doReturn(mappings).when(messageLogInfoFilter).createWhereMappings();

        StringBuilder result = messageLogInfoFilter.createWhereQuery(fromQuery);
        Assertions.assertTrue(result.toString().contains(messageCriteria));
    }

    @Test
    public void createWhereQuery_MessageTableNotDirectly() {
        StringBuilder fromQuery = new StringBuilder(" from UserMessageLog log , UserMessage message left join log.messageInfo info left join message.messageProperties.property propsFrom ");

        String messageCriteria = "message.messageInfo = info ";
        String propsCriteria = "and propsFrom.name = 'originalSender' ";
        Map<String, List<String>> mappings = ImmutableMap.of(
                "message", Collections.singletonList(messageCriteria),
                "propsFrom", Arrays.asList(messageCriteria, propsCriteria));
        doReturn(mappings).when(messageLogInfoFilter).createWhereMappings();

        StringBuilder result = messageLogInfoFilter.createWhereQuery(fromQuery);
        Assertions.assertTrue(result.toString().contains(messageCriteria));
        Assertions.assertTrue(result.toString().contains(propsCriteria));

    }
}
