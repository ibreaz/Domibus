package eu.domibus.core.message;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author Tiago Miguel
 * @since 3.3
 */
@Service(value = "userMessageLogInfoFilter")
public class UserMessageLogInfoFilter extends MessageLogInfoFilter {

    @Override
    public String filterMessageLogQuery(String column, boolean asc, Map<String, Object> filters, List<String> fields) {
        String query = "select new eu.domibus.core.message.MessageLogInfo(" +
                "message.messageId," +
                "log.messageStatus.messageStatus," +
                "log.notificationStatus.status," +
                "log.mshRole.role," +
                "log.deleted," +
                "log.received," +
                "log.sendAttempts," +
                "log.sendAttemptsMax," +
                "log.nextAttempt," +
                "timezoneOffset.nextAttemptTimezoneId," +
                "timezoneOffset.nextAttemptOffsetSeconds," +
                "message.conversationId," +
                "partyFrom.value," +
                "partyTo.value," +
                (fields.contains(ORIGINAL_SENDER) ? PROPS_FROM_VALUE + "," : "'',") +
                (fields.contains(FINAL_RECIPIENT) ? PROPS_TO_VALUE + "," : "'',") +
                "message.refToMessageId," +
                "log.failed," +
                "log.restored," +
                "message.testMessage," +
                "message.messageFragment," +
                "message.sourceMessage," +
                (fields.contains(MESSAGE_COLLABORATION_INFO_ACTION) ? MESSAGE_COLLABORATION_INFO_ACTION + "," : "'',") +
                (fields.contains(MESSAGE_COLLABORATION_INFO_SERVICE_TYPE) ? MESSAGE_COLLABORATION_INFO_SERVICE_TYPE + "," : "'',") +
                (fields.contains(MESSAGE_COLLABORATION_INFO_SERVICE_VALUE) ? MESSAGE_COLLABORATION_INFO_SERVICE_VALUE + "," : "'',") +
                "log.backend" + "," +
                "0L," +
                "log.archived" +
                ")" +
                getQueryBody(filters, fields);
        StringBuilder result = filterQuery(query, column, asc, filters);
        return result.toString();
    }

    /**
     * Constructs the query body based on different conditions
     *
     * @return String query body
     */
    @Override
    public String getQueryBody(Map<String, Object> allFilters, List<String> fields) {
        final Map<String, Object> filters = getNonEmptyParams(allFilters);
        String query =
                " from UserMessageLog log " +
                        "join log.userMessage message " +

                        "left join log.timezoneOffset timezoneOffset " +

                        "left join message.partyInfo.from.fromPartyId partyFrom " +
                        "left join message.partyInfo.to.toPartyId partyTo ";

        if (!fields.contains(ORIGINAL_SENDER) && !fields.contains(FINAL_RECIPIENT)
                && !filters.containsKey(ORIGINAL_SENDER) && !filters.containsKey(FINAL_RECIPIENT)) {
            return query;
        }

        if (fields.contains(ORIGINAL_SENDER) || filters.containsKey(ORIGINAL_SENDER)) {
            query += "left join message.messageProperties propsFrom ";
        }
        if (fields.contains(FINAL_RECIPIENT) || filters.containsKey(FINAL_RECIPIENT)) {
            query += "left join message.messageProperties propsTo ";
        }
        query += "where ";
        if (fields.contains(ORIGINAL_SENDER) || filters.containsKey(ORIGINAL_SENDER)) {
            query += "propsFrom.name = '" + ORIGINAL_SENDER + "' ";
        }
        if (fields.contains(FINAL_RECIPIENT) || filters.containsKey(FINAL_RECIPIENT)) {
            if (query.contains(ORIGINAL_SENDER)) {
                query += "and ";
            }
            query += "propsTo.name = '" + FINAL_RECIPIENT + "' ";
        }
        return query;
    }


    @Override
    protected String getMainTable() {
        return "UserMessageLog log ";
    }

    @Override
    protected Map<String, List<String>> createFromMappings() {
        Map<String, List<String>> mappings = new HashMap<>();
        String messageTable = " join log.userMessage message ";

        mappings.put("message", Arrays.asList(messageTable));
        mappings.put("propsFrom", Arrays.asList(messageTable, "left join message.messageProperties propsFrom "));
        mappings.put("propsTo", Arrays.asList(messageTable, "left join message.messageProperties propsTo "));
        mappings.put("partyFrom", Arrays.asList(messageTable, "left join message.partyInfo.from.fromPartyId partyFrom "));
        mappings.put("partyTo", Arrays.asList(messageTable, "left join message.partyInfo.to.toPartyId partyTo "));
        return mappings;
    }

    @Override
    protected Map<String, List<String>> createWhereMappings() {
        Map<String, List<String>> mappings = new HashMap<>();
        String messageCriteria = " 1=1 ";
        mappings.put("message", Arrays.asList(messageCriteria));
        mappings.put("propsFrom", Arrays.asList(messageCriteria, "and propsFrom.name = 'originalSender' "));
        mappings.put("propsTo", Arrays.asList(messageCriteria, "and propsTo.name = 'finalRecipient' "));
        return mappings;
    }

}
