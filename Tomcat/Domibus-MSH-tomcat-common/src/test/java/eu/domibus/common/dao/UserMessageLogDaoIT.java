package eu.domibus.common.dao;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.earchive.EArchiveBatchUserMessage;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.api.util.TsidUtil;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.core.message.MessageLogInfoFilter;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.dictionary.MpcDao;
import eu.domibus.core.message.dictionary.NotificationStatusDao;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessagingProcessingException;
import org.apache.commons.lang3.time.DateUtils;
import org.hamcrest.CoreMatchers;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static eu.domibus.api.model.MessageStatus.*;
import static eu.domibus.test.common.BackendConnectorMock.BACKEND_CONNECTOR_NAME;
import static java.util.UUID.randomUUID;
import static org.apache.commons.lang3.StringUtils.equalsAnyIgnoreCase;
import static org.hamcrest.CoreMatchers.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@Transactional
public class UserMessageLogDaoIT extends AbstractTomcatTestIT {
    public static final String TIMEZONE_ID_AMERICA_LOS_ANGELES = "America/Los_Angeles";
    public static final String MPC = "UserMessageLogDaoITMpc";
    private static final String ORIGINAL_USER_PROPERTY_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    private static final String STRICT_ORIGINAL_USER_MATCH_PROPERTY = "domibus.auth.originalUser.matchTypeAndValue.enabled";
    private final static DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserMessageLogDaoIT.class);

    private final static String NUMBER_FORMAT_DEFAULT = "%010d";
    public static final String ORIGINAL_SENDER = "originalSender1";
    public static final String FINAL_RECIPIENT = "finalRecipient2";

    @Autowired
    private UserMessageLogDefaultService userMessageLogService;

    @Autowired
    private DateUtil dateUtil;

    @Autowired
    private MessageDaoTestUtil messageDaoTestUtil;

    @Autowired
    private BackendConnectorProvider backendConnectorProvider;

    private Date before;
    private Date after;
    private Date old;

    private final String deletedNoProperties = "deletedNoProperties" + randomUUID();
    private final String deletedWithProperties = "deletedWithProperties" + randomUUID();
    private final String receivedNoProperties = "receivedNoProperties" + randomUUID();
    private final String receivedWithProperties = "receivedWithProperties" + randomUUID();
    private final String downloadedNoProperties = "downloadedNoProperties" + randomUUID();
    private final String downloadedWithProperties = "downloadedWithProperties" + randomUUID();
    private final String waitingForRetryNoProperties = "waitingForRetryNoProperties" + randomUUID();
    private final String waitingForRetryWithProperties = "waitingForRetryWithProperties" + randomUUID();
    private final String sendFailureNoProperties = "sendFailureNoProperties" + randomUUID();
    private final String sendFailureWithProperties = "sendFailureWithProperties" + randomUUID();
    private final String testDate = randomUUID().toString();
    private long maxEntityId;
    private UserMessageLog msg1;
    private UserMessageLog msg1Fragment;
    private UserMessageLog msg2;
    private UserMessageLog msg3;

    @Autowired
    private MpcDao mpcDao;

    @Autowired
    private NotificationStatusDao notificationStatusDao;

    @Autowired
    TsidUtil tsidUtil;

    @Autowired
    DomibusPropertyProvider domibusPropertyProvider;

    @BeforeEach
    public void setup() throws Exception {
        deleteAllMessages();

        before = dateUtil.fromString("2019-01-01T12:00:00Z");
        Date timeT = dateUtil.fromString("2020-01-01T12:00:00Z");
        after = dateUtil.fromString("2021-01-01T12:00:00Z");
        old = Date.from(before.toInstant().minusSeconds(60 * 60 * 24)); // one day older than "before"

        uploadPMode();
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString()))
                .thenReturn(backendConnectorMock);
        String messageOneId = "msg1-" + randomUUID();
        String messageTwoId = "msg2-" + randomUUID();
        String messageThreeId = "msg3-" + randomUUID();
        String messageFourId = "msg4-" + randomUUID();
        msg1 = receiveMessage(messageOneId, timeT, false);

        msg2 = receiveMessage(messageTwoId, timeT, false);

        msg3 = receiveMessage(messageThreeId, old, false);

        msg1Fragment = receiveMessage(messageFourId, timeT, true);

        messageDaoTestUtil.createUserMessageAndUserMessageLog(testDate, Date.from(ZonedDateTime.now(ZoneOffset.UTC).toInstant()), MSHRole.RECEIVING, MessageStatus.NOT_FOUND, true, MPC, new Date());

        sendMessage(deletedNoProperties, timeT, DELETED, false, new Date());
        sendMessage(receivedNoProperties, timeT, RECEIVED, false, new Date());
        sendMessage(downloadedNoProperties, timeT, DOWNLOADED, false, new Date());
        sendMessage(waitingForRetryNoProperties, timeT, WAITING_FOR_RETRY, false, new Date());
        sendMessage(sendFailureNoProperties, timeT, SEND_FAILURE, false, new Date());

        sendMessage(deletedWithProperties, timeT, DELETED, true, null);
        sendMessage(receivedWithProperties, timeT, RECEIVED, true, null);
        sendMessage(downloadedWithProperties, timeT, DOWNLOADED, true, null);
        sendMessage(waitingForRetryWithProperties, timeT, WAITING_FOR_RETRY, true, null);
        sendMessage(sendFailureWithProperties, timeT, SEND_FAILURE, true, null);

        maxEntityId = tsidUtil.zonedTimeDateToMaxTsid(
                ZonedDateTime.now(ZoneOffset.UTC)
                        .plusDays(1));

        LOG.putMDC(DomibusLogger.MDC_USER, "test_user");
    }

    private void sendMessage(String messageId, Date timeT, MessageStatus status, boolean hasProperties, Date archivedAndExported) throws MessagingProcessingException {
        UserMessageLog userMessageLog = itTestsService.sendMessageWithStatus(status, messageId);
        userMessageLog.setNotificationStatus(notificationStatusDao.findByValue(NotificationStatus.NOTIFIED));
        UserMessage userMessage = userMessageLog.getUserMessage();
        userMessage.setMpc(mpcDao.findOrCreateMpc(MPC));

        Set<MessageProperty> messageProperties = userMessage.getMessageProperties();
        messageProperties.clear();
        if (hasProperties) {
            MessageProperty messageProperty1 = messageDaoTestUtil.createMessageProperty(MessageLogInfoFilter.ORIGINAL_SENDER, ORIGINAL_SENDER, "");
            MessageProperty messageProperty2 = messageDaoTestUtil.createMessageProperty(MessageLogInfoFilter.FINAL_RECIPIENT, FINAL_RECIPIENT, "");
            messageProperties.addAll(Arrays.asList(messageProperty1, messageProperty2));
        }
        itTestsService.setUserMessageLogDates(userMessageLog, timeT, archivedAndExported);
    }

    private UserMessageLog receiveMessage(String messageId, Date timeT, boolean isFragment) throws Exception {
        itTestsService.receiveMessage(messageId);
        UserMessageLog msg = userMessageLogDao.findByMessageId(messageId);
        itTestsService.setUserMessageLogDates(msg, timeT, null);
        if (isFragment) {
            msg.getUserMessage().setMessageFragment(true);
        }
        return msg;
    }

    private void replaceMessageProperties(UserMessageLog userMessageLog,
                                          String originalSender,
                                          String originalSenderType,
                                          String finalRecipient,
                                          String finalRecipientType) {
        Set<MessageProperty> messageProperties = userMessageLog.getUserMessage().getMessageProperties();
        messageProperties.clear();
        messageProperties.add(messageDaoTestUtil.createMessageProperty(MessageLogInfoFilter.ORIGINAL_SENDER, originalSender, Objects.requireNonNullElse(originalSenderType, "")));
        messageProperties.add(messageDaoTestUtil.createMessageProperty(MessageLogInfoFilter.FINAL_RECIPIENT, finalRecipient, Objects.requireNonNullElse(finalRecipientType, "")));
    }

    private void setStrictOriginalUserMatchProperty(String value) {
        setGlobalProperty(STRICT_ORIGINAL_USER_MATCH_PROPERTY, value);
    }

    @BeforeAll
    public static void setTimezone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TIMEZONE_ID_AMERICA_LOS_ANGELES));
    }

    @AfterAll
    public static void resetTimezone() {
        TimeZone.setDefault(null);
    }

    @Test
    public void getSentUserMessagesWithPayloadNotClearedOlderThan_found() {
        List<UserMessageLogDto> downloadedUserMessagesOlderThan =
                userMessageLogDao.getSentUserMessagesOlderThan(dateUtil.fromString(LocalDate.now().getYear() + 2 + "-01-01T12:00:00Z"), MPC, 10, false);
        assertEquals(2, downloadedUserMessagesOlderThan.size());
        assertThat(downloadedUserMessagesOlderThan
                .stream()
                .map(UserMessageLogDto::getMessageId)
                .collect(Collectors.toList()), hasItems(sendFailureNoProperties, sendFailureWithProperties));
    }

    @Test
    public void getSentUserMessagesWithPayloadNotClearedOlderThan_found_eArchive() {
        List<UserMessageLogDto> downloadedUserMessagesOlderThan =
                userMessageLogDao.getSentUserMessagesOlderThan(dateUtil.fromString(LocalDate.now().getYear() + 2 + "-01-01T12:00:00Z"), MPC, 10, true);
        assertEquals(1, downloadedUserMessagesOlderThan.size());
    }

    @Test
    public void getSentUserMessagesWithPayloadNotClearedOlderThan_notFound() {
        List<UserMessageLogDto> deletedUserMessagesOlderThan =
                userMessageLogDao.getSentUserMessagesOlderThan(before, MPC, 10, false);
        assertEquals(0, deletedUserMessagesOlderThan.size());
    }

    @Test
    public void getSentUserMessagesOlderThan_found() {
        List<UserMessageLogDto> downloadedUserMessagesOlderThan =
                userMessageLogDao.getSentUserMessagesOlderThan(dateUtil.fromString(LocalDate.now().getYear() + 2 + "-01-01T12:00:00Z"), MPC, 10, false);
        assertEquals(2, downloadedUserMessagesOlderThan.size());
        assertThat(downloadedUserMessagesOlderThan
                .stream()
                .map(UserMessageLogDto::getMessageId)
                .collect(Collectors.toList()), hasItems(sendFailureNoProperties, sendFailureWithProperties));
    }

    @Test
    public void getSentUserMessagesOlderThan_notFound() {
        List<UserMessageLogDto> deletedUserMessagesOlderThan =
                userMessageLogDao.getSentUserMessagesOlderThan(before, MPC, 10, false);
        assertEquals(0, deletedUserMessagesOlderThan.size());
    }

    @Test
    public void getDownloadedUserMessagesOlderThan_found() {
        List<UserMessageLogDto> downloadedUserMessagesOlderThan =
                userMessageLogDao.getDownloadedUserMessagesOlderThan(after, MPC, 10, false);
        assertEquals(2, downloadedUserMessagesOlderThan.size());
        assertThat(downloadedUserMessagesOlderThan
                .stream()
                .map(UserMessageLogDto::getMessageId)
                .collect(Collectors.toList()), hasItems(downloadedNoProperties, downloadedWithProperties));
    }

    @Test
    public void getDownloadedUserMessagesOlderThan_found_eArchive() {
        List<UserMessageLogDto> downloadedUserMessagesOlderThan =
                userMessageLogDao.getDownloadedUserMessagesOlderThan(after, MPC, 10, true);
        assertEquals(1, downloadedUserMessagesOlderThan.size());
    }

    @Test
    public void getDownloadedUserMessagesOlderThan_notFound() {
        List<UserMessageLogDto> deletedUserMessagesOlderThan =
                userMessageLogDao.getDownloadedUserMessagesOlderThan(before, MPC, 10, false);
        assertEquals(0, deletedUserMessagesOlderThan.size());
    }

    @Test
    public void getUndownloadedUserMessagesOlderThan_found() {
        List<UserMessageLogDto> undownloadedUserMessagesOlderThan =
                userMessageLogDao.getUndownloadedUserMessagesOlderThan(after, MPC, 10, false);
        assertEquals(2, undownloadedUserMessagesOlderThan.size());
        assertThat(undownloadedUserMessagesOlderThan
                .stream()
                .map(UserMessageLogDto::getMessageId)
                .collect(Collectors.toList()), hasItems(receivedNoProperties, receivedWithProperties));
    }

    @Test
    public void getUndownloadedUserMessagesOlderThan_found_eArchive() {
        List<UserMessageLogDto> undownloadedUserMessagesOlderThan =
                userMessageLogDao.getUndownloadedUserMessagesOlderThan(after, MPC, 10, true);
        assertEquals(1, undownloadedUserMessagesOlderThan.size());
    }

    @Test
    public void getUndownloadedUserMessagesOlderThan_notFound() {
        List<UserMessageLogDto> deletedUserMessagesOlderThan =
                userMessageLogDao.getUndownloadedUserMessagesOlderThan(before, MPC, 10, false);
        assertEquals(0, deletedUserMessagesOlderThan.size());
    }

    @Test
    public void getDeletedUserMessagesOlderThan_found() {
        List<UserMessageLogDto> deletedUserMessagesOlderThan =
                userMessageLogDao.getDeletedUserMessagesOlderThan(after, MPC, 10, false);
        assertEquals(2, deletedUserMessagesOlderThan.size());
        assertThat(deletedUserMessagesOlderThan
                .stream()
                .map(UserMessageLogDto::getMessageId)
                .collect(Collectors.toList()), hasItems(deletedNoProperties, deletedWithProperties));
    }

    @Test
    public void getDeletedUserMessagesOlderThan_found_eArchive() {
        List<UserMessageLogDto> deletedUserMessagesOlderThan =
                userMessageLogDao.getDeletedUserMessagesOlderThan(after, MPC, 10, true);
        assertEquals(1, deletedUserMessagesOlderThan.size());
    }

    @Test
    public void currentAndFutureDateTimesSavedInUtcIrrespectiveOfApplicationTimezone() {
        UserMessageLog retryMessage = userMessageLogDao.findByMessageId(testDate, MSHRole.RECEIVING);
        Assertions.assertNotNull(retryMessage, "Should have found a retry message");

        final Date now = dateUtil.getUtcDate();
        Assertions.assertTrue(dateUtil.getDiffMinutesBetweenDates(now, retryMessage.getReceived()) < 10,
                "Should have saved the received date in UTC, irrespective of the application timezone " +
                        "(difference to UTC current date time less than 10 minutes)");
    }

    private Map<String, String> getProperties(List<UserMessageLogDto> deletedUserMessagesOlderThan, String deletedWithProperties) {
        return deletedUserMessagesOlderThan.stream()
                .filter(userMessageLogDto -> equalsAnyIgnoreCase(userMessageLogDto.getMessageId(), deletedWithProperties))
                .findAny()
                .map(UserMessageLogDto::getProperties)
                .orElse(null);
    }

    @Test
    public void getDeletedUserMessagesOlderThan_notFound() {
        List<UserMessageLogDto> deletedUserMessagesOlderThan =
                userMessageLogDao.getDeletedUserMessagesOlderThan(before, MPC, 10, false);
        assertEquals(0, deletedUserMessagesOlderThan.size());
    }

    @Test
    public void testCount() {
        Map<String, Object> filters = Stream.of(new Object[][]{
                {"receivedFrom", before},
                {"receivedTo", after},
        }).collect(Collectors.toMap(data -> (String) data[0], data -> data[1]));

        long count = userMessageLogDao.countEntries(filters);

        assertEquals(13, count);
    }

    @Test
    public void testCountWithMoreFilters() {
        Map<String, Object> filters = Stream.of(new Object[][]{
                {"receivedFrom", before},
                {"receivedTo", after},
                {"mshRole", MSHRole.RECEIVING},
                {"messageStatus", RECEIVED},
        }).collect(Collectors.toMap(data -> (String) data[0], data -> data[1]));

        long count = userMessageLogDao.countEntries(filters);

        assertEquals(3, count);
    }

    @Test
    public void testFindAllInfoPaged() {
        Map<String, Object> filters = Stream.of(new Object[][]{
                {"receivedFrom", before},
                {"receivedTo", after},
        }).collect(Collectors.toMap(data -> (String) data[0], data -> data[1]));

        List<MessageLogInfo> messages = userMessageLogDao.findAllInfoPaged(0, 100, "received", true, filters, Collections.emptyList());

        assertEquals(13, messages.size());

        long count = userMessageLogDao.countEntries(filters);

        assertEquals(count, messages.size());
    }

    @Test
    public void findMessagesToDelete() {
        final ZonedDateTime currentDate = ZonedDateTime.now(ZoneOffset.UTC);
        final ZonedDateTime startDate = currentDate.minusDays(1);
        final ZonedDateTime endDate = currentDate.plusDays(1);
        final String finalRecipient = FINAL_RECIPIENT;

        Long idPkStartDate = tsidUtil.zonedTimeDateToTsid(startDate);
        Long idPkEndDate = tsidUtil.zonedTimeDateToTsid(endDate);
        List<UserMessageLogDto> message = userMessageLogDao.findMessagesToDeleteNotInFinalStatus(finalRecipient, idPkStartDate, idPkEndDate);
        assertEquals(3, message.size());
    }

    @Test
    public void findFailedMessages() {
        final ZonedDateTime currentDate = ZonedDateTime.now(ZoneOffset.UTC);
        final ZonedDateTime startDate = currentDate.minusDays(1);
        final ZonedDateTime endDate = currentDate.plusDays(1);
        final String finalRecipient = FINAL_RECIPIENT;

        Long idPkStartDate = tsidUtil.zonedTimeDateToTsid(startDate);
        Long idPkEndDate = tsidUtil.zonedTimeDateToTsid(endDate);

        List<String> message = userMessageLogDao.findFailedMessages(finalRecipient, null, idPkStartDate, idPkEndDate);
        assertEquals(1, message.size());
    }

    @Test
    public void findFailedMessages_all() {
        final ZonedDateTime currentDate = ZonedDateTime.now(ZoneOffset.UTC);
        final ZonedDateTime startDate = currentDate.minusDays(1);
        final ZonedDateTime endDate = currentDate.plusDays(1);

        Long idPkStartDate = tsidUtil.zonedTimeDateToTsid(startDate);
        Long idPkEndDate = tsidUtil.zonedTimeDateToTsid(endDate);

        List<String> message = userMessageLogDao.findFailedMessages(null, null, idPkStartDate, idPkEndDate);
        assertEquals(2, message.size());
    }

    @Test
    public void findFailedMessages_unknownFinalRecipient() {
        final ZonedDateTime currentDate = ZonedDateTime.now(ZoneOffset.UTC);
        final ZonedDateTime startDate = currentDate.minusDays(1);
        final ZonedDateTime endDate = currentDate.plusDays(1);

        Long idPkStartDate = tsidUtil.zonedTimeDateToTsid(startDate);
        Long idPkEndDate = tsidUtil.zonedTimeDateToTsid(endDate);

        List<String> message = userMessageLogDao.findFailedMessages("unknown", null, idPkStartDate, idPkEndDate);
        assertEquals(0, message.size());
    }

    @Test
    public void findFailedMessages_originalSender() {
        final ZonedDateTime currentDate = ZonedDateTime.now(ZoneOffset.UTC);
        final ZonedDateTime startDate = currentDate.minusDays(1);
        final ZonedDateTime endDate = currentDate.plusDays(1);

        Long idPkStartDate = tsidUtil.zonedTimeDateToTsid(startDate);
        Long idPkEndDate = tsidUtil.zonedTimeDateToTsid(endDate);

        List<String> message = userMessageLogDao.findFailedMessages(FINAL_RECIPIENT, ORIGINAL_SENDER, idPkStartDate, idPkEndDate);
        assertEquals(1, message.size());
    }

    @Test
    public void findFailedMessages_originalSender_notFound() {
        final ZonedDateTime currentDate = ZonedDateTime.now(ZoneOffset.UTC);
        final ZonedDateTime startDate = currentDate.minusDays(1);
        final ZonedDateTime endDate = currentDate.plusDays(1);

        Long idPkStartDate = tsidUtil.zonedTimeDateToTsid(startDate);
        Long idPkEndDate = tsidUtil.zonedTimeDateToTsid(endDate);

        List<String> message = userMessageLogDao.findFailedMessages(FINAL_RECIPIENT, "notExists", idPkStartDate, idPkEndDate);
        assertEquals(0, message.size());
    }

    @Test
    public void findFailedMessagesWithOutDates() {
        List<String> message = userMessageLogDao.findFailedMessages(null, null, null, null);
        assertEquals(2, message.size());
    }

    @Test
    public void testFindMessagesForArchiving_oldest() {
        UserMessageLog msg = userMessageLogDao.findByMessageId(downloadedWithProperties, MSHRole.SENDING);

        List<EArchiveBatchUserMessage> messagesForArchiving = userMessageLogDao.findMessagesForArchivingAsc(0L, maxEntityId, 100);
        assertThat(messagesForArchiving.stream()
                        .map(EArchiveBatchUserMessage::getMessageId)
                        .collect(Collectors.toList()),
                hasItems(msg1.getUserMessage().getMessageId(),
                        msg2.getUserMessage().getMessageId(),
                        msg3.getUserMessage().getMessageId(),
                        receivedWithProperties,
                        downloadedWithProperties));
    }

    @Test
    public void testFindMessagesForArchiving_rest() {
        UserMessageLog msg1 = userMessageLogDao.findByMessageId(this.msg1.getUserMessage().getMessageId(), this.msg1.getUserMessage().getMshRole().getRole());

        List<EArchiveBatchUserMessage> messagesForArchiving = userMessageLogDao.findMessagesForArchivingAsc(msg1.getEntityId(), maxEntityId, 20);
        assertEquals(4, messagesForArchiving.size());
    }

    @Test
    public void updateStatusToArchived() {
        List<UserMessageLog> allUserMessageLogs = messageDaoTestUtil.getAllUserMessageLogs();
        List<Long> resultList = allUserMessageLogs.stream().map(AbstractNoGeneratedPkEntity::getEntityId).collect(Collectors.toList());

        userMessageLogDao.update(resultList, userMessageLogDao::updateArchivedBatched);

        List<UserMessageLog> result = messageDaoTestUtil.getAllUserMessageLogs();

        for (UserMessageLog uml : result) {
            em.refresh(uml);
            Assertions.assertNotNull(uml.getArchived());
        }
    }


    @Test
    public void updateStatusToExported() {
        List<UserMessageLog> allUserMessageLogs = messageDaoTestUtil.getAllUserMessageLogs();
        List<Long> resultList = allUserMessageLogs.stream().map(AbstractNoGeneratedPkEntity::getEntityId).collect(Collectors.toList());

        userMessageLogDao.update(resultList, userMessageLogDao::updateExportedBatched);

        List<UserMessageLog> result = messageDaoTestUtil.getAllUserMessageLogs();

        for (UserMessageLog uml : result) {
            em.refresh(uml);
            Assertions.assertNotNull(uml.getExported());
        }
    }

    @Test
    public void findRetryMessages() {
        List<Long> retryMessages = userMessageLogDao.findRetryMessages(0, 999999999999999999L, 1000 /* maxMessageCount */);

        assertEquals(2, retryMessages.size());
    }

    @Test
    public void findMessagesNotFinalAsc() {
        List<EArchiveBatchUserMessage> retryMessages = userMessageLogDao.findMessagesNotFinalAsc(0, 999999999999999999L);

        assertEquals(1, retryMessages.size());
    }

    @Test
    public void getMessageStatus_messageId() {
        MessageStatus messageStatus = userMessageLogDao.getMessageStatus(msg1.getUserMessage().getEntityId());

        assertEquals(RECEIVED, messageStatus);
    }

    @Test
    public void getMessageStatus_entityId() {
        MessageStatus messageStatus = userMessageLogDao.getMessageStatus(msg1.getEntityId());

        assertEquals(RECEIVED, messageStatus);
    }

    @Test
    public void getMessageStatus_messageIdNotFound() {
        MessageStatus messageStatus = userMessageLogDao.getMessageStatus("notfound", MSHRole.RECEIVING);

        assertEquals(NOT_FOUND, messageStatus);
    }

    @Test
    public void getMessageStatus_entityIdNotFound() {
        MessageStatus messageStatus = userMessageLogDao.getMessageStatus(12234567890L);

        assertEquals(NOT_FOUND, messageStatus);
    }

    @Test
    public void findByMessageIdSafely_notfound() {
        UserMessageLog userMessageLog = userMessageLogDao.findByMessageIdSafely("notFound", MSHRole.SENDING);

        assertNull(userMessageLog);
    }

    @Test
    public void findByMessageIdSafely_ok() {
        UserMessageLog userMessageLog = userMessageLogDao.findByMessageIdSafely(msg1.getUserMessage().getMessageId(),
                msg1.getUserMessage().getMshRole().getRole());

        Assertions.assertNotNull(userMessageLog);
    }

    @Test
    public void findByEntityId() {
        UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(msg1.getEntityId());

        Assertions.assertNotNull(userMessageLog);
    }

    @Test
    public void findByEntityId_notFound() {
        UserMessageLog userMessageLog = userMessageLogDao.findByEntityId(12234567890L);

        assertNull(userMessageLog);
    }

    @Test
    public void findByEntityIdWithUserMessage_initializesDetachedMessage() {
        long entityId = msg1.getEntityId();
        String messageId = msg1.getUserMessage().getMessageId();
        em.flush();
        em.clear(); // Ensure the lookup does not reuse the entities loaded during setup.

        UserMessageLog userMessageLog = userMessageLogDao.findByEntityIdWithUserMessage(entityId);
        em.clear(); // Access below must not depend on an attached Hibernate session.

        Assertions.assertNotNull(userMessageLog);
        assertEquals(entityId, userMessageLog.getEntityId());
        assertEquals(RECEIVED, userMessageLog.getMessageStatus());
        assertEquals(MSHRole.RECEIVING, userMessageLog.getMshRole().getRole());

        UserMessage userMessage = userMessageLog.getUserMessage();
        Assertions.assertNotNull(userMessage);
        assertEquals(entityId, userMessage.getEntityId());
        assertEquals(messageId, userMessage.getMessageId());
        Assertions.assertNotNull(userMessage.getMpcValue());
        Assertions.assertNotNull(userMessage.getActionValue());
        Assertions.assertNotNull(userMessage.getServiceValue());
        Assertions.assertNotNull(userMessage.getPartyInfo().getFromParty());
        Assertions.assertNotNull(userMessage.getPartyInfo().getToParty());
        Assertions.assertFalse(userMessage.getMessageProperties().isEmpty());
        userMessage.getMessageProperties().forEach(property -> Assertions.assertNotNull(property.getValue()));
    }

    @Test
    public void findByEntityIdWithUserMessage_notFound() {
        assertNull(userMessageLogDao.findByEntityIdWithUserMessage(12234567890L));
    }

    @Test
    public void findByEntityIdSafely() {
        UserMessageLog userMessageLog = userMessageLogService.findByEntityId(msg1.getEntityId());

        Assertions.assertNotNull(userMessageLog);
    }

    @Test
    public void findByEntityIdSafely_notFound() {
        UserMessageLog userMessageLog = userMessageLogService.findByEntityId(12234567890L);

        assertNull(userMessageLog);
    }

    @Test
    public void setMessageStatus_DELETED() {
        userMessageLogDao.setMessageStatus(msg1, DELETED);

        UserMessageLog byEntityId = userMessageLogDao.findByEntityId(msg1.getEntityId());
        assertEquals(DELETED, byEntityId.getMessageStatus());
        Assertions.assertNotNull(byEntityId.getDeleted());
        assertNull(byEntityId.getAcknowledged());
        assertNull(byEntityId.getDownloaded());
        assertNull(byEntityId.getFailed());
    }

    @Test
    public void setMessageStatus_ACKNOWLEDGED() {
        userMessageLogDao.setMessageStatus(msg1, ACKNOWLEDGED);

        UserMessageLog byEntityId = userMessageLogDao.findByEntityId(msg1.getEntityId());
        assertEquals(ACKNOWLEDGED, byEntityId.getMessageStatus());
        assertNull(byEntityId.getDeleted());
        Assertions.assertNotNull(byEntityId.getAcknowledged());
        assertNull(byEntityId.getDownloaded());
        assertNull(byEntityId.getFailed());
    }

    @Test
    public void setMessageStatus_ACKNOWLEDGED_WITH_WARNING() {
        userMessageLogDao.setMessageStatus(msg1, ACKNOWLEDGED_WITH_WARNING);

        UserMessageLog byEntityId = userMessageLogDao.findByEntityId(msg1.getEntityId());
        assertEquals(ACKNOWLEDGED_WITH_WARNING, byEntityId.getMessageStatus());
        assertNull(byEntityId.getDeleted());
        Assertions.assertNotNull(byEntityId.getAcknowledged());
        assertNull(byEntityId.getDownloaded());
        assertNull(byEntityId.getFailed());
    }

    @Test
    public void setMessageStatus_DOWNLOADED() {
        userMessageLogDao.setMessageStatus(msg1, DOWNLOADED);

        UserMessageLog byEntityId = userMessageLogDao.findByEntityId(msg1.getEntityId());
        assertEquals(DOWNLOADED, byEntityId.getMessageStatus());
        assertNull(byEntityId.getDeleted());
        assertNull(byEntityId.getAcknowledged());
        Assertions.assertNotNull(byEntityId.getDownloaded());
        assertNull(byEntityId.getFailed());
    }

    @Test
    public void setMessageStatus_SEND_FAILURE() {
        userMessageLogDao.setMessageStatus(msg1, SEND_FAILURE);

        UserMessageLog byEntityId = userMessageLogDao.findByEntityId(msg1.getEntityId());
        assertEquals(SEND_FAILURE, byEntityId.getMessageStatus());
        assertNull(byEntityId.getDeleted());
        assertNull(byEntityId.getAcknowledged());
        assertNull(byEntityId.getDownloaded());
        Assertions.assertNotNull(byEntityId.getFailed());
    }

    @Test
    public void findBackendForMessageId() {
        String backendForMessageId = userMessageLogDao.findBackendForMessageId(msg1.getUserMessage().getMessageId(), msg1.getUserMessage().getMshRole().getRole());
        assertEquals(BACKEND_CONNECTOR_NAME, backendForMessageId);
    }

    @Test
    public void setAsNotified() {
        userMessageLogDao.setAsNotified(msg1);

        UserMessageLog byEntityId = userMessageLogDao.findByEntityId(msg1.getEntityId());
        assertEquals(NotificationStatus.NOTIFIED, byEntityId.getNotificationStatus().getStatus());
    }

    @Test
    public void findAllInfoPaged() {
        List<MessageLogInfo> messages = userMessageLogDao.findAllInfoPaged(0, 5, "BACKEND", true, new HashMap<>(), Collections.emptyList());
        assertEquals(5, messages.size());
    }

    @Test
    @Transactional
    public void findMessagesToDeleteInFinalStatus() {
        String originalUser = "pluginUser1";
        String originalSender = originalUser;
        String finalRecipient = "pluginUser2";
        String originalSender2 = finalRecipient;

        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1", new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, finalRecipient, originalSender);
        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2", new Date(), MSHRole.SENDING, ACKNOWLEDGED, originalSender, finalRecipient);

        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg3", new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, originalSender2, originalSender2);

        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg4", new Date(), MSHRole.RECEIVING, RECEIVED_WITH_WARNINGS, finalRecipient, originalSender);
        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg5", new Date(), MSHRole.SENDING, SEND_FAILURE, originalSender, finalRecipient);

        Calendar c = Calendar.getInstance();
        c.setTime(new Date());
        c.add(Calendar.DATE, -1);

        Long startDate = tsidUtil.dateToTsid(c.getTime());

        c.setTime(new Date());
        c.add(Calendar.DATE, 1);
        Long endDate = tsidUtil.dateToTsid(c.getTime());

        List<UserMessageLogDto> msgs = userMessageLogDao.findMessagesToDeleteInFinalStatus(originalUser, startDate, endDate);

        assertEquals(2, msgs.size());
    }

    @Test
    @Transactional
    public void findMessagesToDeleteInFinalStatus_originalUserValueMatchesTypedPropertiesWhenStrictDisabled() {
        String originalUser = "pluginUser1";
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog receivingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, finalRecipient, originalUser);
        replaceMessageProperties(receivingMessage, originalUser, ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog sendingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, originalUser, finalRecipient);
        replaceMessageProperties(sendingMessage, originalUser, "urn:test:alternate-type", finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog notMatchingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg3-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUserX", finalRecipient);
        replaceMessageProperties(notMatchingMessage, "pluginUserX", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Calendar c = Calendar.getInstance();
        c.setTime(new Date());
        c.add(Calendar.DATE, -1);
        Long startDate = tsidUtil.dateToTsid(c.getTime());

        c.setTime(new Date());
        c.add(Calendar.DATE, 1);
        Long endDate = tsidUtil.dateToTsid(c.getTime());

        setStrictOriginalUserMatchProperty("false");
        List<UserMessageLogDto> msgs = userMessageLogDao.findMessagesToDeleteInFinalStatus(originalUser, startDate, endDate);

        assertEquals(2, msgs.size());
        assertThat(msgs.stream().map(UserMessageLogDto::getMessageId).collect(Collectors.toList()),
                hasItems(receivingMessage.getUserMessage().getMessageId(), sendingMessage.getUserMessage().getMessageId()));
    }


    @Test
    @Transactional
    public void findMessagesToDeleteNotInFinalStatus() {
        String originalUser = "pluginUser1";
        String originalSender = originalUser;
        String finalRecipient = "pluginUser2";
        String originalSender2 = finalRecipient;

        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1", new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, finalRecipient, originalSender);
        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2", new Date(), MSHRole.SENDING, ACKNOWLEDGED, originalSender, finalRecipient);

        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg3", new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, originalSender2, originalSender2);

        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg4", new Date(), MSHRole.RECEIVING, RECEIVED_WITH_WARNINGS, finalRecipient, originalSender);
        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg5", new Date(), MSHRole.SENDING, SEND_FAILURE, originalSender, finalRecipient);

        Calendar c = Calendar.getInstance();
        c.setTime(new Date());
        c.add(Calendar.DATE, -1);
        Long startDate = tsidUtil.dateToTsid(c.getTime());

        c.setTime(new Date());
        c.add(Calendar.DATE, 1);
        Long endDate = tsidUtil.dateToTsid(c.getTime());

        List<UserMessageLogDto> msgs = userMessageLogDao.findMessagesToDeleteNotInFinalStatus(originalUser, startDate, endDate);

        assertEquals(2, msgs.size());
    }

    @Test
    @Transactional
    public void findFailedMessages_originalSenderTypeAndValueMatchWhenStrictEnabled() {
        String originalUser = ORIGINAL_USER_PROPERTY_TYPE + ":pluginUser1";
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog matchingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUser1", finalRecipient);
        replaceMessageProperties(matchingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog differentTypeMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUser1", finalRecipient);
        replaceMessageProperties(differentTypeMessage, "pluginUser1", "urn:test:alternate-type", finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Calendar c = Calendar.getInstance();
        c.setTime(new Date());
        c.add(Calendar.DATE, -1);
        Long startDate = tsidUtil.dateToTsid(c.getTime());

        c.setTime(new Date());
        c.add(Calendar.DATE, 1);
        Long endDate = tsidUtil.dateToTsid(c.getTime());

        setStrictOriginalUserMatchProperty("true");
        try {
            List<String> messages = userMessageLogDao.findFailedMessages(finalRecipient, originalUser, startDate, endDate);

            assertEquals(1, messages.size());
            assertThat(messages, hasItem(matchingMessage.getUserMessage().getMessageId()));
            assertThat(messages, not(hasItem(differentTypeMessage.getUserMessage().getMessageId())));
        } finally {
            setStrictOriginalUserMatchProperty("false");
        }
    }

    @Test
    @Transactional
    public void findFailedMessages_originalSenderValueMatchesTypedPropertiesWhenStrictDisabled() {
        String originalUser = "pluginUser1";
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog matchingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUser1", finalRecipient);
        replaceMessageProperties(matchingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog alternateTypeMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUser1", finalRecipient);
        replaceMessageProperties(alternateTypeMessage, "pluginUser1", "urn:test:alternate-type", finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog notMatchingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg3-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUserX", finalRecipient);
        replaceMessageProperties(notMatchingMessage, "pluginUserX", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Calendar c = Calendar.getInstance();
        c.setTime(new Date());
        c.add(Calendar.DATE, -1);
        Long startDate = tsidUtil.dateToTsid(c.getTime());

        c.setTime(new Date());
        c.add(Calendar.DATE, 1);
        Long endDate = tsidUtil.dateToTsid(c.getTime());

        setStrictOriginalUserMatchProperty("false");
        List<String> messages = userMessageLogDao.findFailedMessages(finalRecipient, originalUser, startDate, endDate);

        assertEquals(2, messages.size());
        assertThat(messages, hasItems(matchingMessage.getUserMessage().getMessageId(), alternateTypeMessage.getUserMessage().getMessageId()));
        assertThat(messages, not(hasItem(notMatchingMessage.getUserMessage().getMessageId())));
    }

    @Test
    @Transactional
    public void findFailedMessages_originalSenderValueMatchesUntypedPropertiesWhenStrictEnabled() {
        String originalUser = "pluginUser1";
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog matchingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUser1", finalRecipient);
        replaceMessageProperties(matchingMessage, "pluginUser1", null, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog differentTypeMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUser1", finalRecipient);
        replaceMessageProperties(differentTypeMessage, "pluginUser1", "urn:test:alternate-type", finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Calendar c = Calendar.getInstance();
        c.setTime(new Date());
        c.add(Calendar.DATE, -1);
        Long startDate = tsidUtil.dateToTsid(c.getTime());

        c.setTime(new Date());
        c.add(Calendar.DATE, 1);
        Long endDate = tsidUtil.dateToTsid(c.getTime());

        setStrictOriginalUserMatchProperty("true");
        try {
            List<String> messages = userMessageLogDao.findFailedMessages(finalRecipient, originalUser, startDate, endDate);

            assertEquals(1, messages.size());
            assertThat(messages, hasItem(matchingMessage.getUserMessage().getMessageId()));
            assertThat(messages, not(hasItem(differentTypeMessage.getUserMessage().getMessageId())));
        } finally {
            setStrictOriginalUserMatchProperty("false");
        }
    }

    @Test
    @Transactional
    public void findFailedMessages_originalSenderAndFinalRecipientIgnoreCaseWhenStrictEnabled() {
        String originalUser = (ORIGINAL_USER_PROPERTY_TYPE + ":PluginUser1").toUpperCase(Locale.ROOT);
        String finalRecipient = "PLUGINUSER2";

        messageDaoTestUtil.clear();

        UserMessageLog matchingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.SENDING, SEND_FAILURE, "pluginUser1", "pluginUser2");
        replaceMessageProperties(matchingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, "pluginUser2", ORIGINAL_USER_PROPERTY_TYPE);

        Calendar c = Calendar.getInstance();
        c.setTime(new Date());
        c.add(Calendar.DATE, -1);
        Long startDate = tsidUtil.dateToTsid(c.getTime());

        c.setTime(new Date());
        c.add(Calendar.DATE, 1);
        Long endDate = tsidUtil.dateToTsid(c.getTime());

        setStrictOriginalUserMatchProperty("true");
        try {
            List<String> messages = userMessageLogDao.findFailedMessages(finalRecipient, originalUser, startDate, endDate);

            assertEquals(1, messages.size());
            assertThat(messages, hasItem(matchingMessage.getUserMessage().getMessageId()));
        } finally {
            setStrictOriginalUserMatchProperty("false");
        }
    }

    @Test
    @Transactional
    public void findAllInfoPaged_roleUserOwnershipTypeAndValueMatchWhenStrictEnabled() {
        String originalUser = ORIGINAL_USER_PROPERTY_TYPE + ":pluginUser1";
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog receivingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, finalRecipient, "pluginUser1");
        replaceMessageProperties(receivingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog sendingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUser1", finalRecipient);
        replaceMessageProperties(sendingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog differentTypeMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg3-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUser1", finalRecipient);
        replaceMessageProperties(differentTypeMessage, "pluginUser1", "urn:test:alternate-type", finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Map<String, Object> filters = new HashMap<>();
        filters.put(MessageLogInfoFilter.ROLE_USER_OWNERSHIP, originalUser);

        setStrictOriginalUserMatchProperty("true");
        try {
            List<MessageLogInfo> messages = userMessageLogDao.findAllInfoPaged(0, 20, "messageId", true, filters, Collections.emptyList());

            assertEquals(2, messages.size());
            assertThat(messages.stream().map(MessageLogInfo::getMessageId).collect(Collectors.toList()),
                    hasItems(receivingMessage.getUserMessage().getMessageId(), sendingMessage.getUserMessage().getMessageId()));
            assertThat(messages.stream().map(MessageLogInfo::getMessageId).collect(Collectors.toList()),
                    not(hasItem(differentTypeMessage.getUserMessage().getMessageId())));
        } finally {
            setStrictOriginalUserMatchProperty("false");
        }
    }

    @Test
    @Transactional
    public void findAllInfoPaged_roleUserOwnershipValueMatchesTypedPropertiesWhenStrictDisabled() {
        String originalUser = "pluginUser1";
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog receivingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, finalRecipient, "pluginUser1");
        replaceMessageProperties(receivingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog sendingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUser1", finalRecipient);
        replaceMessageProperties(sendingMessage, "pluginUser1", "urn:test:alternate-type", finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog notMatchingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg3-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUserX", finalRecipient);
        replaceMessageProperties(notMatchingMessage, "pluginUserX", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Map<String, Object> filters = new HashMap<>();
        filters.put(MessageLogInfoFilter.ROLE_USER_OWNERSHIP, originalUser);

        setStrictOriginalUserMatchProperty("false");
        List<MessageLogInfo> messages = userMessageLogDao.findAllInfoPaged(0, 20, "messageId", true, filters, Collections.emptyList());

        assertEquals(2, messages.size());
        assertThat(messages.stream().map(MessageLogInfo::getMessageId).collect(Collectors.toList()),
                hasItems(receivingMessage.getUserMessage().getMessageId(), sendingMessage.getUserMessage().getMessageId()));
        assertThat(messages.stream().map(MessageLogInfo::getMessageId).collect(Collectors.toList()),
                not(hasItem(notMatchingMessage.getUserMessage().getMessageId())));
    }

    @Test
    @Transactional
    public void findAllInfoPaged_roleUserOwnershipValueMatchesUntypedPropertiesWhenStrictEnabled() {
        String originalUser = "pluginUser1";
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog receivingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, finalRecipient, "pluginUser1");
        replaceMessageProperties(receivingMessage, "pluginUser1", null, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog sendingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUser1", finalRecipient);
        replaceMessageProperties(sendingMessage, "pluginUser1", null, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog differentTypeMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg3-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUser1", finalRecipient);
        replaceMessageProperties(differentTypeMessage, "pluginUser1", "urn:test:alternate-type", finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Map<String, Object> filters = new HashMap<>();
        filters.put(MessageLogInfoFilter.ROLE_USER_OWNERSHIP, originalUser);

        setStrictOriginalUserMatchProperty("true");
        try {
            List<MessageLogInfo> messages = userMessageLogDao.findAllInfoPaged(0, 20, "messageId", true, filters, Collections.emptyList());

            assertEquals(2, messages.size());
            assertThat(messages.stream().map(MessageLogInfo::getMessageId).collect(Collectors.toList()),
                    hasItems(receivingMessage.getUserMessage().getMessageId(), sendingMessage.getUserMessage().getMessageId()));
            assertThat(messages.stream().map(MessageLogInfo::getMessageId).collect(Collectors.toList()),
                    not(hasItem(differentTypeMessage.getUserMessage().getMessageId())));
        } finally {
            setStrictOriginalUserMatchProperty("false");
        }
    }

    @Test
    @Transactional
    public void findAllInfoPaged_roleUserOwnershipTypeAndValueIgnoreCaseWhenStrictEnabled() {
        String originalUser = (ORIGINAL_USER_PROPERTY_TYPE + ":PluginUser1").toUpperCase(Locale.ROOT);
        String finalRecipient = "pluginUser2";

        messageDaoTestUtil.clear();

        UserMessageLog receivingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1-" + randomUUID(), new Date(), MSHRole.RECEIVING, MessageStatus.RECEIVED, finalRecipient, "pluginUser1");
        replaceMessageProperties(receivingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        UserMessageLog sendingMessage = messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2-" + randomUUID(), new Date(), MSHRole.SENDING, ACKNOWLEDGED, "pluginUser1", finalRecipient);
        replaceMessageProperties(sendingMessage, "pluginUser1", ORIGINAL_USER_PROPERTY_TYPE, finalRecipient, ORIGINAL_USER_PROPERTY_TYPE);

        Map<String, Object> filters = new HashMap<>();
        filters.put(MessageLogInfoFilter.ROLE_USER_OWNERSHIP, originalUser);

        setStrictOriginalUserMatchProperty("true");
        try {
            List<MessageLogInfo> messages = userMessageLogDao.findAllInfoPaged(0, 20, "messageId", true, filters, Collections.emptyList());

            assertEquals(2, messages.size());
            assertThat(messages.stream().map(MessageLogInfo::getMessageId).collect(Collectors.toList()),
                    hasItems(receivingMessage.getUserMessage().getMessageId(), sendingMessage.getUserMessage().getMessageId()));
        } finally {
            setStrictOriginalUserMatchProperty("false");
        }
    }

    @Test
    public void getMessageStatusById() {
        String messageId = msg1.getUserMessage().getMessageId();
        MessageStatus messageStatus = userMessageLogDao.getMessageStatusById(messageId);
        assertEquals(RECEIVED, messageStatus);
    }

    @Test
    public void findBackendForMessageEntityId() {
        String backend = userMessageLogDao.findBackendForMessageEntityId(msg1.getUserMessage().getEntityId());
        assertEquals(BACKEND_CONNECTOR_NAME, backend);
    }

    @Test
    public void deleteMessageLogs() {
        int nrOfDeletedRows = userMessageLogDao.deleteMessageLogs(Collections.singletonList(msg1.getEntityId()));
        assertEquals(1, nrOfDeletedRows);
    }

    @Test
    @Transactional
    public void findUnsentMessageIds() {
        messageDaoTestUtil.clear();

        String originalUser = "pluginUser1";
        String originalSender = originalUser;
        String finalRecipient = "pluginUser2";
        String originalSender2 = finalRecipient;

        messageDaoTestUtil.createUserMessageAndUserMessageLog("not_found1", dateUtil.getDateMinutesAgo(5), MSHRole.SENDING, MessageStatus.SEND_ENQUEUED, finalRecipient, originalSender);
        messageDaoTestUtil.createUserMessageAndUserMessageLog("not_found2", dateUtil.getDateMinutesAgo(5), MSHRole.SENDING, MessageStatus.WAITING_FOR_RETRY, finalRecipient, originalSender);


        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg1", dateUtil.getDateMinutesAgo(10), MSHRole.SENDING, MessageStatus.SEND_ENQUEUED, finalRecipient, originalSender);
        messageDaoTestUtil.createUserMessageAndUserMessageLog("msg2", dateUtil.getDateMinutesAgo(10), MSHRole.SENDING, WAITING_FOR_RETRY, finalRecipient, originalSender);
        UserMessageLog notFound3 = messageDaoTestUtil.createUserMessageAndUserMessageLog("not_found3", dateUtil.getDateMinutesAgo(10), MSHRole.SENDING, WAITING_FOR_RETRY, finalRecipient, originalSender);
        messageDaoTestUtil.createUserMessageAndUserMessageLog("not_found4", dateUtil.getDateMinutesAgo(10), MSHRole.SENDING, SEND_ENQUEUED, finalRecipient, originalSender);


        List<UserMessageLogDto> unsentMessageDtos = userMessageLogDao.findUnsentMessageIds(dateUtil.getDateMinutesAgo(10), notFound3.getEntityId(), 1000);
        List<String> unsentMessageIds = unsentMessageDtos.stream().map(UserMessageLogDto::getMessageId).collect(Collectors.toList());

        Assertions.assertEquals(2, unsentMessageIds.size());
        MatcherAssert.assertThat(unsentMessageIds, CoreMatchers.allOf(
                hasItem("msg1"),
                hasItem("msg2"),
                not(hasItem("not_found1")),
                not(hasItem("not_found2")),
                not(hasItem("not_found3")),
                not(hasItem("not_found4"))));
    }

    /**
     * Test that messages with CREATED status are NOT selected for retry.
     * CREATED status is used by REST plugin for draft messages awaiting attachments or explicit send request.
     */
    @Test
    @Transactional
    public void findRetryMessages_excludesCreatedStatus() {
        messageDaoTestUtil.clear();

        String finalRecipient = "finalRecipient";
        String originalSender = "originalSender";

        // Create a message with CREATED status - should NOT be selected for retry
        UserMessageLog createdMsg = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "created_msg_" + randomUUID(), new Date(), MSHRole.SENDING, MessageStatus.CREATED, finalRecipient, originalSender);
        // Set nextAttempt to past (simulating retry conditions)
        createdMsg.setNextAttempt(DateUtils.addMinutes(new Date(), -10));
        createdMsg.setSendAttempts(1);
        createdMsg.setSendAttemptsMax(5);

        // Create a message with WAITING_FOR_RETRY status - should be selected for retry
        UserMessageLog waitingMsg = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "waiting_msg_" + randomUUID(), new Date(), MSHRole.SENDING, MessageStatus.WAITING_FOR_RETRY, finalRecipient, originalSender);
        waitingMsg.setNextAttempt(DateUtils.addMinutes(new Date(), -10));
        waitingMsg.setSendAttempts(1);
        waitingMsg.setSendAttemptsMax(5);

        em.flush();

        List<Long> retryMessages = userMessageLogDao.findRetryMessages(0, 999999999999999999L, 1000);

        // Only the WAITING_FOR_RETRY message should be selected, not the CREATED one
        assertThat(retryMessages, hasItem(waitingMsg.getEntityId()));
        assertThat(retryMessages, not(hasItem(createdMsg.getEntityId())));
    }

    /**
     * Test that messages with CREATED status are NOT selected for archiving.
     * CREATED messages are draft messages that should not be archived.
     */
    @Test
    @Transactional
    public void findMessagesForArchivingAsc_excludesCreatedStatus() {
        messageDaoTestUtil.clear();

        // Create a message with CREATED status - should NOT be selected for archiving
        // Using overload with archived=null so messages are eligible for archiving query
        messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "created_msg_" + randomUUID(), new Date(), MSHRole.SENDING, MessageStatus.CREATED, true, MPC, null);

        // Create a message with ACKNOWLEDGED status - should be selected for archiving
        UserMessageLog acknowledgedMsg = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "acknowledged_msg_" + randomUUID(), new Date(), MSHRole.SENDING, MessageStatus.ACKNOWLEDGED, true, MPC, null);

        em.flush();

        List<EArchiveBatchUserMessage> archiveMessages = userMessageLogDao.findMessagesForArchivingAsc(0, 999999999999999999L, 1000);

        // Only successful messages (ACKNOWLEDGED) should be selected for archiving
        List<Long> archiveEntityIds = archiveMessages.stream()
                .map(EArchiveBatchUserMessage::getUserMessageEntityId)
                .collect(Collectors.toList());

        assertThat(archiveEntityIds, hasItem(acknowledgedMsg.getEntityId()));
        // CREATED is not in getSuccessfulStates(), so it won't be archived
        assertEquals(1, archiveMessages.size());
    }

    /**
     * Test that messages with CREATED status ARE included in "not final" messages.
     * This is used for monitoring/alerting purposes.
     */
    @Test
    @Transactional
    public void findMessagesNotFinalAsc_includesCreatedStatus() {
        messageDaoTestUtil.clear();

        // Create a message with CREATED status - should be included in not-final
        // Using overload with archived=null so messages are eligible for archiving query
        UserMessageLog createdMsg = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "created_msg_" + randomUUID(), new Date(), MSHRole.SENDING, MessageStatus.CREATED, true, MPC, null);

        // Create a message with ACKNOWLEDGED status - should NOT be in not-final (it's final)
        messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "acknowledged_msg_" + randomUUID(), new Date(), MSHRole.SENDING, MessageStatus.ACKNOWLEDGED, true, MPC, null);

        // Create a message with SEND_ENQUEUED status - should be included in not-final
        UserMessageLog enqueuedMsg = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "enqueued_msg_" + randomUUID(), new Date(), MSHRole.SENDING, MessageStatus.SEND_ENQUEUED, true, MPC, null);

        em.flush();

        List<EArchiveBatchUserMessage> notFinalMessages = userMessageLogDao.findMessagesNotFinalAsc(0, 999999999999999999L);

        List<Long> notFinalEntityIds = notFinalMessages.stream()
                .map(EArchiveBatchUserMessage::getUserMessageEntityId)
                .collect(Collectors.toList());

        // CREATED and SEND_ENQUEUED should be in not-final states
        assertThat(notFinalEntityIds, hasItem(createdMsg.getEntityId()));
        assertThat(notFinalEntityIds, hasItem(enqueuedMsg.getEntityId()));
        assertEquals(2, notFinalMessages.size());
    }
}
