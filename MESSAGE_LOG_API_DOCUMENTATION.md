# Message Log Filtering API for Domibus Plugins

## Overview

This implementation provides a clean, decoupled way for Domibus plugins to access message log filtering functionality without depending on internal REST layer classes.

## Architecture

### Plugin API Layer
- **`MessageLogExtService`** (`Domibus-plugin-api`) - Service interface for querying message logs
- **`MessageLogFilterDTO`** (`Domibus-ext-model`) - Filter criteria (no REST annotations)
- **`MessageLogDTO`** (`Domibus-ext-model`) - Single message log entry
- **`MessageLogResultDTO`** (`Domibus-ext-model`) - Paginated query results

### Implementation Layer (`Domibus-MSH-ext-services-delegate`)
- **`MessageLogServiceDelegate`** - Implementation that bridges to internal services
- **`MessageLogExtMapper`** - Converts between DTOs and internal models

## Usage in Your Plugin

### 1. Inject the Service

```java
@RestController
@RequestMapping("/your-plugin/api")
public class YourPluginController {
    
    @Autowired
    private MessageLogExtService messageLogExtService;
    
    // ... your methods
}
```

### 2. Create a Filter

```java
MessageLogFilterDTO filter = new MessageLogFilterDTO();

// Pagination
filter.setPage(0);
filter.setPageSize(20);

// Sorting
filter.setOrderBy("received");
filter.setAsc(false); // descending

// Message type
filter.setMessageType(MessageType.USER_MESSAGE);

// Party filters
filter.setFromPartyId("sender-party");
filter.setToPartyId("receiver-party");

// Status filters
filter.setMessageStatus(MessageStatus.ACKNOWLEDGED);
filter.setNotificationStatus(NotificationStatus.NOTIFIED);

// Date range
filter.setReceivedFrom(new Date(startTimestamp));
filter.setReceivedTo(new Date(endTimestamp));

// Other filters
filter.setConversationId("conv-123");
filter.setOriginalSender("sender@example.com");
filter.setFinalRecipient("receiver@example.com");
filter.setMshRole(MSHRole.SENDING);
filter.setTestMessage(false);

// Apply default time filters (recommended for most cases)
filter.setApplyDefaultFilters(true);

// Specify which fields to return (optional)
filter.setFields(Arrays.asList(
    "messageId", "conversationId", "fromPartyId", 
    "toPartyId", "messageStatus", "received"
));
```

### 3. Query Messages

```java
try {
    // Get paginated results
    MessageLogResultDTO result = messageLogExtService.getMessageLog(filter);
    
    List<MessageLogDTO> messages = result.getMessageLogEntries();
    long totalCount = result.getCount();
    int currentPage = result.getPage();
    int pageSize = result.getPageSize();
    
    // Process messages
    for (MessageLogDTO message : messages) {
        System.out.println("Message ID: " + message.getMessageId());
        System.out.println("Status: " + message.getMessageStatus());
        System.out.println("Received: " + message.getReceived());
        // ... other fields
    }
    
    // Or just count
    long count = messageLogExtService.countMessages(filter);
    
} catch (AuthenticationExtException e) {
    // User not authenticated or doesn't have permissions
} catch (MessageMonitorExtException e) {
    // Error during query
}
```

## Available Filter Properties

| Property | Type | Description |
|----------|------|-------------|
| `page` | int | Page number (0-based) |
| `pageSize` | int | Number of results per page |
| `asc` | Boolean | Sort ascending (true) or descending (false) |
| `orderBy` | String | Field to sort by |
| `messageId` | String | Filter by message ID |
| `conversationId` | String | Filter by conversation ID |
| `mshRole` | MSHRole | SENDING or RECEIVING |
| `messageType` | MessageType | USER_MESSAGE or SIGNAL_MESSAGE |
| `processingType` | ProcessingType | PUSH or PULL |
| `messageStatus` | MessageStatus | ACKNOWLEDGED, SEND_FAILURE, etc. |
| `notificationStatus` | NotificationStatus | NOTIFIED, NOT_REQUIRED, etc. |
| `fromPartyId` | String | Sender party ID |
| `toPartyId` | String | Receiver party ID |
| `refToMessageId` | String | Reference to another message |
| `originalSender` | String | Original sender address |
| `finalRecipient` | String | Final recipient address |
| `receivedFrom` | Date | Start of date range |
| `receivedTo` | Date | End of date range |
| `testMessage` | Boolean | Filter test messages |
| `action` | String | Message action |
| `serviceType` | String | Service type |
| `serviceValue` | String | Service value |
| `fields` | List&lt;String&gt; | Fields to include in results |
| `applyDefaultFilters` | Boolean | Apply default time window |

## MessageLogDTO Fields

Each `MessageLogDTO` contains:

```java
- messageId: String
- conversationId: String
- fromPartyId: String
- toPartyId: String
- messageStatus: MessageStatus
- notificationStatus: NotificationStatus
- mshRole: MSHRole
- messageType: MessageType
- processingType: ProcessingType
- received: Date
- downloaded: Date
- deleted: Date
- sendAttempts: int
- sendAttemptsMax: int
- nextAttempt: Date
- nextAttemptTimezoneId: String
- nextAttemptOffsetSeconds: Integer
- originalSender: String
- finalRecipient: String
- refToMessageId: String
- failed: Date
- restored: Date
- testMessage: Boolean
- messageFragment: Boolean
- sourceMessage: Boolean
- action: String
- serviceType: String
- serviceValue: String
- pluginType: String
- partLength: Long
- archived: Date
- exported: Date
- acknowledged: Date
- securityProfile: String
```

## Security

The service respects Domibus security:
- User must be authenticated
- User must have `ROLE_ADMIN` or `ROLE_USER`
- Results are filtered based on user permissions (e.g., `finalRecipient` for `ROLE_USER`)

## Examples

### Get Recent Failed Messages

```java
MessageLogFilterDTO filter = new MessageLogFilterDTO();
filter.setMessageStatus(MessageStatus.SEND_FAILURE);
filter.setMessageType(MessageType.USER_MESSAGE);
filter.setOrderBy("failed");
filter.setAsc(false);
filter.setPageSize(50);

MessageLogResultDTO result = messageLogExtService.getMessageLog(filter);
```

### Count Messages by Conversation

```java
MessageLogFilterDTO filter = new MessageLogFilterDTO();
filter.setConversationId("CONV-2025-001");
filter.setApplyDefaultFilters(false);

long count = messageLogExtService.countMessages(filter);
```

### Get Messages for Specific Party in Last Hour

```java
Date oneHourAgo = new Date(System.currentTimeMillis() - 3600000);
Date now = new Date();

MessageLogFilterDTO filter = new MessageLogFilterDTO();
filter.setFromPartyId("my-party-id");
filter.setReceivedFrom(oneHourAgo);
filter.setReceivedTo(now);
filter.setApplyDefaultFilters(false);

MessageLogResultDTO result = messageLogExtService.getMessageLog(filter);
```

## Implementation Details

### Why This Approach?

1. **Clean separation** - Plugin-API remains free of REST/web concerns
2. **Type safety** - Uses domain enums (MessageStatus, MSHRole, etc.)
3. **Security** - Leverages existing Domibus authentication/authorization
4. **Reusability** - Any plugin can use this service
5. **Maintainability** - Changes to REST layer don't affect plugins

### Files Created

**In `Domibus-ext-model`:**
- `eu/domibus/ext/domain/messagelog/MessageLogFilterDTO.java`
- `eu/domibus/ext/domain/messagelog/MessageLogDTO.java`
- `eu/domibus/ext/domain/messagelog/MessageLogResultDTO.java`

**In `Domibus-plugin-api`:**
- `eu/domibus/ext/services/MessageLogExtService.java`

**In `Domibus-MSH-ext-services-delegate`:**
- `eu/domibus/ext/delegate/services/message/MessageLogServiceDelegate.java`
- `eu/domibus/ext/delegate/mapper/MessageLogExtMapper.java`

### Spring Configuration

No XML configuration needed - uses `@Service` annotations and Spring component scanning.

## Testing

```java
@RunWith(SpringRunner.class)
@SpringBootTest
public class MessageLogExtServiceTest {
    
    @Autowired
    private MessageLogExtService messageLogExtService;
    
    @Test
    public void testGetMessageLog() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setPageSize(10);
        
        MessageLogResultDTO result = messageLogExtService.getMessageLog(filter);
        
        assertNotNull(result);
        assertNotNull(result.getMessageLogEntries());
    }
}
```

## Migration Path

If you were planning to move `MessageLogFilterRequestRO` to plugin-api, this approach is better because:

1. ✅ No REST annotations in plugin-api
2. ✅ Cleaner DTOs designed for plugin use
3. ✅ Service interface instead of direct REST access
4. ✅ Better encapsulation of Domibus internals
5. ✅ Easier to maintain and evolve independently

## Support

For questions or issues:
1. Check existing message log queries in Domibus-MSH
2. Review `MessageLogResource` for REST examples
3. Examine `MessagesLogService` for internal implementation
4. Consult Domibus plugin development documentation
