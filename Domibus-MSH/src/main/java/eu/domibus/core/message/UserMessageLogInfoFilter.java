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
                "log.messageStatus.entityId," +
                "log.notificationStatus.entityId," +
                "log.mshRole.entityId," +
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
                (fields.contains(MESSAGE_ACTION) ? MESSAGE_COLLABORATION_INFO_ACTION + "," : "'',") +
                (fields.contains(MESSAGE_SERVICE_TYPE) ? MESSAGE_COLLABORATION_INFO_SERVICE_TYPE + "," : "'',") +
                (fields.contains(MESSAGE_SERVICE_VALUE) ? MESSAGE_COLLABORATION_INFO_SERVICE_VALUE + "," : "'',") +
                "log.backend" + "," +
                "0L," +
                "log.archived" +
                ")" +
                getQueryBody(filters, fields);
        StringBuilder result = filterQuery(query, column, asc, filters);
        return result.toString();
    }

    protected String getBaseQueryBody() {
        return " from UserMessageLog log " +
                "join log.userMessage message " +
                "left join log.timezoneOffset timezoneOffset ";
    }


    @Override
    protected String getMainTable() {
        return "UserMessageLog log ";
    }

    protected String getMessageTable() {
        return " join log.userMessage message ";
    }

}
