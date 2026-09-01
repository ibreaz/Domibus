package eu.domibus.core.message;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.common.MessageDaoTestUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.*;

import static java.util.UUID.randomUUID;

/**
 * Core Integration Test for {@link UserMessageLogInfoFilter} HQL query generation and execution.
 * Extends {@link AbstractTomcatTestIT} to use the real Domibus Spring context without custom mocks.
 * Pre-populates messages in database before test run and cleans them up after.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public class UserMessageLogInfoFilterTestIT extends AbstractTomcatTestIT {

    public static final String MPC = "UserMessageLogInfoFilterITMpc";

    @Autowired
    private UserMessageLogInfoFilter userMessageLogInfoFilter;

    @Autowired
    private MessageDaoTestUtil messageDaoTestUtil;

    private final List<Long> createdMessageIds = new ArrayList<>();

    private final String senderValue = "sender_" + randomUUID();
    private final String recipientValue = "recipient_" + randomUUID();

    @BeforeEach
    public void setUp() {
        Date now = new Date();
        // Create sample messages in DB: with and without properties
        createdMessageIds.add(messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "msg_no_props_" + randomUUID(), now, MSHRole.SENDING, MessageStatus.RECEIVED, false, MPC, new Date()
        ).getEntityId());

        createdMessageIds.add(messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "msg_with_props_" + randomUUID(), now, MSHRole.SENDING, MessageStatus.RECEIVED, senderValue, recipientValue
        ).getEntityId());
    }

    @AfterEach
    public void tearDown() {
        if (!createdMessageIds.isEmpty()) {
            messageDaoTestUtil.deleteMessages(createdMessageIds);
            createdMessageIds.clear();
        }
    }

    @Test
    public void testGetFilterMessageLogQuery_WithoutOriginalSenderFilterParam_OnlyRequestedInFields() {
        Map<String, Object> emptyFilters = Collections.emptyMap();
        List<String> requestedFields = Arrays.asList("originalSender", "finalRecipient");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, emptyFilters, requestedFields);

        Assertions.assertNotNull(query, "Generated HQL query should not be null");

        // 1. Verify that outer LEFT JOINs use the HQL WITH clause for property name constraints
        Assertions.assertTrue(query.contains("left join message.messageProperties propsFrom with propsFrom.name = 'originalSender'"),
                "propsFrom join must use HQL WITH clause");
        Assertions.assertTrue(query.contains("left join message.messageProperties propsTo with propsTo.name = 'finalRecipient'"),
                "propsTo join must use HQL WITH clause");

        // 2. Verify that WHERE clause does NOT contain propsFrom.name or propsTo.name constraints
        String whereClause = query.contains("where") ? query.substring(query.indexOf("where")) : "";
        Assertions.assertFalse(whereClause.contains("propsFrom.name"),
                "WHERE clause must not contain propsFrom.name when filter parameter is omitted");
        Assertions.assertFalse(whereClause.contains("propsTo.name"),
                "WHERE clause must not contain propsTo.name when filter parameter is omitted");
    }

    @Test
    public void testGetFilterMessageLogQuery_WithOriginalSenderFilterParam() {
        Map<String, Object> filters = Collections.singletonMap("originalSender", senderValue);
        List<String> requestedFields = Arrays.asList("originalSender", "finalRecipient");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, filters, requestedFields);

        // 1. Verify WITH clause on LEFT JOIN
        Assertions.assertTrue(query.contains("left join message.messageProperties propsFrom with propsFrom.name = 'originalSender'"),
                "propsFrom join must use WITH clause for property name");

        // 2. Verify WHERE clause filters by value parameter propsFrom.value = :originalSender
        String whereClause = query.contains("where") ? query.substring(query.indexOf("where")) : "";
        Assertions.assertTrue(whereClause.contains("propsFrom.value = :originalSender"),
                "WHERE clause should filter by originalSender value parameter when filter is passed");
        Assertions.assertFalse(whereClause.contains("propsFrom.name = 'originalSender'"),
                "WHERE clause must not contain propsFrom.name = 'originalSender'");
    }

    @Test
    public void testGetFilterMessageLogQuery_NeitherFilterNorFieldRequested() {
        Map<String, Object> emptyFilters = Collections.emptyMap();
        List<String> requestedFields = Collections.singletonList("messageId");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, emptyFilters, requestedFields);

        // Verify propsFrom join is omitted entirely when originalSender is not filtered and not projected
        Assertions.assertFalse(query.contains("propsFrom"),
                "propsFrom join should be omitted when originalSender is neither filtered nor requested in fields");
    }

    @Test
    public void testGetFilterMessageLogQuery_WithAgreementRef() {
        Map<String, Object> emptyFilters = Collections.emptyMap();
        List<String> requestedFields = Arrays.asList("agreementRef", "agreementRefType");

        String query = userMessageLogInfoFilter.getFilterMessageLogQuery("entityId", true, emptyFilters, requestedFields);

        Assertions.assertTrue(query.contains("message.agreementRef.entityId"),
                "Query must include message.agreementRef.entityId projection when agreementRef or agreementRefType is in requested fields");
    }
}
