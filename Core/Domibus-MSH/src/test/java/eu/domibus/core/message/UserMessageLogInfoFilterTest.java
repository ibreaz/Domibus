package eu.domibus.core.message;

import com.google.common.collect.ImmutableMap;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.core.message.dictionary.*;
import jakarta.persistence.TypedQuery;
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

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.mockito.Mockito.*;

import static org.mockito.Mockito.*;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserMessageLogInfoFilterTest {

    private static final String QUERY = "select new eu.domibus.api.message.MessageLogInfo(log.entityId,message.messageId,log.messageStatus.entityId,log.notificationStatus.entityId,log.mshRole.entityId,log.deleted,log.received,log.sendAttempts,log.sendAttemptsMax,log.nextAttempt,log.timezoneOffset.entityId,message.conversationId,message.mpc.value,message.partyInfo.from.fromPartyId.entityId,message.partyInfo.from.fromRole.entityId,message.partyInfo.to.toPartyId.entityId,message.partyInfo.to.toRole.entityId,'','',message.refToMessageId,log.failed,log.restored,message.testMessage,message.messageFragment,message.sourceMessage,log.autoSendIfComplete,0L,0L,0L,log.backend,0L,log.archived,log.exported,log.downloaded,log.acknowledged,log.processingType,log.securityProfile,log.modificationTime) from UserMessageLog log join log.userMessage message left join message.messageProperties propsFrom with propsFrom.name = 'originalSender' left join message.messageProperties propsTo with propsTo.name = 'finalRecipient'  where log.notificationStatus = :notificationStatus and message.partyInfo.from.fromPartyId IN :fromPartyId and log.sendAttemptsMax = :sendAttemptsMax and propsFrom.value = :originalSender and log.received <= :receivedTo and message.conversationId = :conversationId and message.messageId = :messageId and message.refToMessageId = :refToMessageId and log.received = :received and log.sendAttempts = :sendAttempts and propsTo.value = :finalRecipient and log.nextAttempt = :nextAttempt and log.messageStatus = :messageStatus and log.deleted = :deleted and log.received >= :receivedFrom and message.partyInfo.to.toPartyId IN :toPartyId and log.mshRole = :mshRole";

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

    @Mock
    TsidUtil tsidUtil;

    @InjectMocks
    UserMessageLogInfoFilter userMessageLogInfoFilter;

    private static HashMap<String, Object> filters = new HashMap<>();

    @BeforeAll
    public static void before() {
        filters = MessageLogInfoFilterTest.returnFilters();
    }

    @Test
    public void createUserMessageLogInfoFilter() {
        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("column", true, filters, Collections.emptyList());

        Assertions.assertEquals(QUERY, query);
    }

    @Test
    public void testGetHQLKeyConversationId() {
        Assertions.assertEquals("message.conversationId", userMessageLogInfoFilter.getHQLKey("conversationId"));
    }

    @Test
    public void testGetHQLKeyMessageId() {
        Assertions.assertEquals("log.messageStatus", userMessageLogInfoFilter.getHQLKey("messageStatus"));
    }

    @Test
    public void testFilterQuery() {
        StringBuilder resultQuery = userMessageLogInfoFilter.filterQuery("select * from table where column = ''", "messageId", true, filters);
        String resultQueryString = resultQuery.toString();
        Assertions.assertTrue(resultQueryString.contains("log.notificationStatus = :notificationStatus"));
        Assertions.assertTrue(resultQueryString.contains("and message.partyInfo.from.fromPartyId IN :fromPartyId"));
        Assertions.assertTrue(resultQueryString.contains("log.sendAttemptsMax = :sendAttemptsMax"));
        Assertions.assertTrue(resultQueryString.contains("propsFrom.value = :originalSender"));
        Assertions.assertTrue(resultQueryString.contains("log.received <= :receivedTo"));
        Assertions.assertTrue(resultQueryString.contains("message.messageId = :messageId"));
        Assertions.assertTrue(resultQueryString.contains("message.refToMessageId = :refToMessageId"));
        Assertions.assertTrue(resultQueryString.contains("log.received = :received"));
        Assertions.assertTrue(resultQueryString.contains("log.sendAttempts = :sendAttempts"));
        Assertions.assertTrue(resultQueryString.contains("propsTo.value = :finalRecipient"));
        Assertions.assertTrue(resultQueryString.contains("log.nextAttempt = :nextAttempt"));
        Assertions.assertTrue(resultQueryString.contains("log.messageStatus = :messageStatus"));
        Assertions.assertTrue(resultQueryString.contains("log.deleted = :deleted"));
        Assertions.assertTrue(resultQueryString.contains("log.received >= :receivedFrom"));
        Assertions.assertTrue(resultQueryString.contains("message.partyInfo.to.toPartyId IN :toPartyId"));
        Assertions.assertTrue(resultQueryString.contains("log.mshRole = :mshRole"));
        Assertions.assertTrue(resultQueryString.contains("order by message.messageId asc"));
    }

    @Test
    public void testFilterQueryWithStatusList() {
        HashMap<String, Object> filters = MessageLogInfoFilterTest.returnFilters();
        filters.put("messageStatus", Arrays.asList("CREATED", "SEND_ENQUEUED"));

        StringBuilder resultQuery = userMessageLogInfoFilter.filterQuery("select * from table where column = ''", "messageId", true, filters);

        Assertions.assertTrue(resultQuery.toString().contains("log.messageStatus IN :messageStatus"));
    }

    @Test
    public void testCountMessageLogQuery() {
        Map<String, Object> filters = ImmutableMap.of(
                "messageId", "111",
                "fromPartyId", "222",
                "serviceType", "serviceType1",
                "serviceValue", "serviceValue1",
                "originalSender", "333");

        String result = userMessageLogInfoFilter.getCountMessageLogQuery(filters);

        Assertions.assertTrue(result.contains(userMessageLogInfoFilter.getMainTable()));
        Assertions.assertTrue(result.contains("left join message.messageProperties propsFrom"));
        Assertions.assertTrue(result.contains("propsFrom.name = 'originalSender'"));
        Assertions.assertFalse(result.contains("left join message.messageProperties propsTo"));
        Assertions.assertFalse(result.contains("left join message.partyInfo.from.fromPartyId"));
        Assertions.assertTrue(result.contains("message.partyInfo.from.fromPartyId IN :fromPartyId"));
        Assertions.assertFalse(result.contains("message.partyInfo.to.toPartyId IN :toPartyId"));
        Assertions.assertTrue(result.contains("message.service IN :serviceType"));
        Assertions.assertTrue(result.contains("message.service IN :serviceValue"));
    }

    @Test
    public void testCountMessageLogQuery1() {
        Map<String, Object> filters = ImmutableMap.of(
                "messageId", "111",
                "fromPartyId", "222",
                "serviceType", "serviceType1",
                "serviceValue", "serviceValue1",
                "originalSender", "333");

        String result = userMessageLogInfoFilter.getFilterMessageLogQuery("column", true, filters, Collections.emptyList());

        Assertions.assertTrue(result.contains(userMessageLogInfoFilter.getMainTable()));
        Assertions.assertTrue(result.contains("left join message.messageProperties propsFrom"));
        Assertions.assertTrue(result.contains("propsFrom.name = 'originalSender'"));
        Assertions.assertFalse(result.contains("left join message.messageProperties propsTo"));
        Assertions.assertFalse(result.contains("left join message.partyInfo.from.fromPartyId"));
        Assertions.assertTrue(result.contains("message.partyInfo.from.fromPartyId IN :fromPartyId"));
        Assertions.assertFalse(result.contains("message.partyInfo.to.toPartyId IN :toPartyId"));
        Assertions.assertTrue(result.contains("message.service IN :serviceType"));
        Assertions.assertTrue(result.contains("message.service IN :serviceValue"));
    }

    @Test
    public void testMessageLogIdQueryExcludesSplitAndJoinMessagesWithNullableFlags() {
        Map<String, Object> restoreFilters = Map.of(
                MessageLogInfoFilter.SOURCE_MESSAGE, false,
                MessageLogInfoFilter.MESSAGE_FRAGMENT, false);

        String query = userMessageLogInfoFilter.getMessageLogIdQuery(restoreFilters);

        Assertions.assertTrue(query.contains("join log.userMessage message"));
        Assertions.assertTrue(query.contains("coalesce(message.sourceMessage, false) = :sourceMessage"));
        Assertions.assertTrue(query.contains("coalesce(message.messageFragment, false) = :messageFragment"));

        TypedQuery<Long> typedQuery = mock(TypedQuery.class);
        userMessageLogInfoFilter.applyParameters(typedQuery, restoreFilters);
        verify(typedQuery).setParameter(MessageLogInfoFilter.SOURCE_MESSAGE, false);
        verify(typedQuery).setParameter(MessageLogInfoFilter.MESSAGE_FRAGMENT, false);
        verifyNoMoreInteractions(typedQuery);
    }

    @Test
    public void testMessageLogIdQueryWithoutSplitAndJoinFiltersIsUnchanged() {
        String query = userMessageLogInfoFilter.getMessageLogIdQuery(Collections.emptyMap());

        Assertions.assertEquals("select log.id  from UserMessageLog log ", query);
    }

    @Test
    public void testGetFilterMessageLogQuery_UsesHqlWithClauseForPropertiesLeftJoin() {
        Map<String, Object> emptyFilters = Collections.emptyMap();
        List<String> requestedFields = Arrays.asList("originalSender", "finalRecipient");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, emptyFilters, requestedFields);

        // Verify that join conditions use HQL WITH clause (preserving OUTER LEFT JOIN semantics)
        Assertions.assertTrue(query.contains("left join message.messageProperties propsFrom with propsFrom.name = 'originalSender'"),
                "propsFrom join should use WITH clause");
        Assertions.assertTrue(query.contains("left join message.messageProperties propsTo with propsTo.name = 'finalRecipient'"),
                "propsTo join should use WITH clause");

        // Verify WHERE clause does NOT contain propsFrom.name or propsTo.name conditions
        String whereClause = query.contains("where") ? query.substring(query.indexOf("where")) : "";
        Assertions.assertFalse(whereClause.contains("propsFrom.name"),
                "WHERE clause must NOT constrain propsFrom.name as top-level filter");
        Assertions.assertFalse(whereClause.contains("propsTo.name"),
                "WHERE clause must NOT constrain propsTo.name as top-level filter");
    }
}
