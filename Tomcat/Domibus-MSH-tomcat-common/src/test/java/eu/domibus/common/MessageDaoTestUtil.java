package eu.domibus.common;

import eu.domibus.api.model.*;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.ReceiptDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.dictionary.*;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.retention.UserMessageDeletionService;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.signal.SignalMessageLogDao;
import eu.domibus.core.message.testservice.TestService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.ITTestsService;
import joptsimple.internal.Strings;
import org.apache.commons.lang3.time.DateUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@Component
public class MessageDaoTestUtil {
    public static final String MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC";
    public static final String DEFAULT_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC";
    public static final String PULL_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull";
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageDaoTestUtil.class);

    @Autowired
    UserMessageLogDao userMessageLogDao;

    @Autowired
    SignalMessageLogDao signalMessageLogDao;

    @Autowired
    UserMessageDao userMessageDao;
    @Autowired
    MpcDao mpcDao;

    @Autowired
    SignalMessageDao signalMessageDao;

    @Autowired
    MessagePropertyDao propertyDao;

    @Autowired
    ActionDao actionDao;

    @Autowired
    ServiceDao serviceDao;

    @Autowired
    MshRoleDao mshRoleDao;

    @Autowired
    MessageStatusDao messageStatusDao;

    @Autowired
    NotificationStatusDao notificationStatusDao;

    @Autowired
    PartyRoleDao partyRoleDao;

    @Autowired
    PartyIdDao partyIdDao;

    @Autowired
    private ITTestsService itTestsService;

    @Autowired
    UserMessageRawEnvelopeDao userMessageRawEnvelopeDao;

    @Autowired
    PartInfoDao partInfoDao;

    @Autowired
    PartPropertyDao partPropertyDao;

    @PersistenceContext(unitName = JPAConstants.PERSISTENCE_UNIT_NAME)
    protected EntityManager em;

    @Autowired
    UserMessageDeletionService deletionService;

    final static String PARTY_ID_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    final static String SENDER_ROLE = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender";
    final static String RECEIVER_ROLE = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver";
    @Autowired
    private ReceiptDao receiptDao;


    @Transactional
    public SignalMessage createSignalMessageLog(String msgId, Date received) {
        return createSignalMessageLog(msgId, received, MSHRole.RECEIVING, MessageStatus.RECEIVED);
    }

    @Transactional
    public SignalMessage createSignalMessageLog(String msgId, Date received, MSHRole mshRole, MessageStatus messageStatus) {
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(msgId);
        userMessage.setMshRole(mshRoleDao.findOrCreate(mshRole == MSHRole.RECEIVING ? MSHRole.SENDING : MSHRole.RECEIVING));
        userMessage.setConversationId("conversation-" + msgId);

        MessageProperty messageProperty1 = propertyDao.findOrCreateProperty("originalSender", "originalSender1", "");
        MessageProperty messageProperty2 = propertyDao.findOrCreateProperty("finalRecipient", "finalRecipient2", "");
        userMessage.setMessageProperties(new HashSet<>(Arrays.asList(messageProperty1, messageProperty2)));

        SignalMessage signal = new SignalMessage();
        signal.setUserMessage(userMessage);
        signal.setSignalMessageId("signal-" + msgId);
        signal.setMshRole(mshRoleDao.findOrCreate(mshRole));
        signalMessageDao.create(signal);

        SignalMessageLog signalMessageLog = new SignalMessageLog();
        signalMessageLog.setReceived(received);
        signalMessageLog.setMshRole(mshRoleDao.findOrCreate(mshRole));
        signalMessageLog.setMessageStatus(messageStatusDao.findOrCreate(messageStatus));

        signalMessageLog.setSignalMessage(signal);
        signalMessageLogDao.create(signalMessageLog);

        return signal;
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received, MSHRole mshRole, MessageStatus messageStatus, boolean isTestMessage, boolean properties, String mpc, Date archivedAndExported, boolean fragment) {
        String originalSender = null, finalRecipient = null;
        if (properties) {
            originalSender = "originalSender1";
            finalRecipient = "finalRecipient2";
        }
        return createUserMessageAndUserMessageLog(msgId, received, mshRole, messageStatus, isTestMessage, mpc, archivedAndExported, originalSender, finalRecipient, fragment);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId,
                                                             Date received,
                                                             eu.domibus.common.MSHRole mshRole,
                                                             eu.domibus.common.MessageStatus messageStatus,
                                                             boolean isTestMessage,
                                                             boolean properties,
                                                             String mpc,
                                                             Date archivedAndExported,
                                                             boolean fragment) {
        return createUserMessageAndUserMessageLog(
                msgId,
                received,
                toApiMshRole(mshRole),
                toApiMessageStatus(messageStatus),
                isTestMessage,
                properties,
                mpc,
                archivedAndExported,
                fragment);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received, MSHRole mshRole, MessageStatus messageStatus, boolean isTestMessage, String mpc, Date archivedAndExported,
                                                             String originalSender, String finalRecipient, boolean fragment) {
        LOG.info("Create UserMessageLog [{}]", msgId);
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId(msgId);
        userMessage.setConversationId("conversation-" + msgId);
        userMessage.setMshRole(mshRoleDao.findOrCreate(mshRole));

        if (!Strings.isNullOrEmpty(originalSender) || !Strings.isNullOrEmpty(finalRecipient)) {
            MessageProperty messageProperty1 = propertyDao.findOrCreateProperty("originalSender", originalSender, "");
            MessageProperty messageProperty2 = propertyDao.findOrCreateProperty("finalRecipient", finalRecipient, "");
            userMessage.setMessageProperties(new HashSet<>(Arrays.asList(messageProperty1, messageProperty2)));
        }

        PartyInfo partyInfo = new PartyInfo();

        partyInfo.setFrom(createFrom(SENDER_ROLE, "domibus-blue"));
        partyInfo.setTo(createTo(RECEIVER_ROLE, "domibus-red"));
        userMessage.setPartyInfo(partyInfo);

        final String serviceValue = isTestMessage ? "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/service" : "bdx:noprocess";
        final String serviceType = isTestMessage ? null : "tc1";
        final String actionValue = isTestMessage ? "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/test" : "TC1Leg1";
        userMessage.setService(serviceDao.findOrCreateService(serviceValue, serviceType));
        userMessage.setAction(actionDao.findOrCreateAction(actionValue));

        userMessage.setSourceMessage(false);
        userMessage.setTestMessage(isTestMessage);
        userMessage.setMessageFragment(fragment);
        userMessage.setMpc(mpcDao.findOrCreateMpc(mpc));
        userMessageDao.create(userMessage);

        UserMessageLog userMessageLog = new UserMessageLog();
        userMessageLog.setMshRole(mshRoleDao.findOrCreate(mshRole));
        userMessageLog.setMessageStatus(messageStatusDao.findOrCreate(messageStatus));
        userMessageLog.setBackend(TestService.BACKEND_NAME);
        userMessageLog.setAutoSendIfComplete(true);
        if (messageStatus == MessageStatus.SEND_FAILURE) {
            userMessageLog.setFailed(new Date());
        }
        userMessageLog.setProcessingType(ProcessingType.PUSH);
        itTestsService.setUserMessageLogDates(userMessageLog, received, archivedAndExported);
        userMessageLog.setNotificationStatus(notificationStatusDao.findOrCreate(NotificationStatus.NOTIFIED));

        userMessageLog.setUserMessage(userMessage);
        userMessageLogDao.create(userMessageLog);

        return userMessageLog;
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received, MSHRole mshRole, MessageStatus messageStatus, boolean properties, String mpc, Date archived) {
        return createUserMessageAndUserMessageLog(msgId, received, mshRole, messageStatus, false, properties, mpc, archived, false);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received, MSHRole mshRole, MessageStatus messageStatus) {
        return createUserMessageAndUserMessageLog(msgId, received, mshRole, messageStatus, false, true, MPC, new Date(), false);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId,
                                                             Date received,
                                                             eu.domibus.common.MSHRole mshRole,
                                                             eu.domibus.common.MessageStatus messageStatus) {
        return createUserMessageAndUserMessageLog(msgId, received, mshRole, messageStatus, false, true, MPC, new Date(), false);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received, MessageStatus messageStatus) {
        return createUserMessageAndUserMessageLog(msgId, received, messageStatus, MPC, false);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received) {
        return createUserMessageAndUserMessageLog(msgId, received, MessageStatus.RECEIVED, MPC, false);
    }

    @Transactional
    public UserMessageLog createUserMessageLogFragment(String msgId, Date received) {
        return createUserMessageAndUserMessageLog(msgId, received, MessageStatus.RECEIVED, MPC, true);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received, MSHRole mshRole, MessageStatus messageStatus, String originalSender, String finalRecipient) {
        return createUserMessageAndUserMessageLog(msgId, received, mshRole, messageStatus, false, MPC, new Date(), originalSender, finalRecipient, false);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, Date received, MessageStatus messageStatus, String mpc, boolean fragment) {
        return createUserMessageAndUserMessageLog(msgId, received, MSHRole.RECEIVING, messageStatus, false, true, mpc, null, fragment);
    }

    @Transactional
    public UserMessageLog createUserMessageAndUserMessageLog(String msgId, MSHRole mshRole, Date received, MessageStatus messageStatus, String mpc) {
        return createUserMessageAndUserMessageLog(msgId, received, mshRole, messageStatus, false, true, mpc, null, false);
    }

    @Transactional
    public UserMessageLog createTestMessage(String msgId) {
        UserMessageLog userMessageLog = createUserMessageAndUserMessageLog(msgId, new Date(), MSHRole.SENDING, MessageStatus.ACKNOWLEDGED, true, true, MPC, new Date(), false);

        SignalMessage signal = new SignalMessage();
        signal.setUserMessage(userMessageLog.getUserMessage());
        signal.setSignalMessageId("signal-" + msgId);
        signal.setRefToMessageId(msgId);
        signal.setMshRole(mshRoleDao.findOrCreate(MSHRole.RECEIVING));
        signalMessageDao.create(signal);

        SignalMessageLog signalMessageLog = new SignalMessageLog();
        signalMessageLog.setReceived(new Date());
        signalMessageLog.setMshRole(mshRoleDao.findOrCreate(MSHRole.RECEIVING));
        signalMessageLog.setMessageStatus(messageStatusDao.findOrCreate(MessageStatus.RECEIVED));

        signalMessageLog.setSignalMessage(signal);
        signalMessageLogDao.create(signalMessageLog);

        return userMessageLog;
    }

    public UserMessageLog createTestMessageInSend_Failure(String msgId) {
        UserMessageLog userMessageLog = createUserMessageAndUserMessageLog(msgId, new Date(), MSHRole.SENDING, MessageStatus.SEND_FAILURE, false, MPC, new Date());

        SignalMessage signal = new SignalMessage();
        signal.setUserMessage(userMessageLog.getUserMessage());
        signal.setSignalMessageId("signal-" + msgId);
        signal.setMshRole(mshRoleDao.findOrCreate(MSHRole.RECEIVING));
        signalMessageDao.create(signal);

        SignalMessageLog signalMessageLog = new SignalMessageLog();
        signalMessageLog.setReceived(new Date());
        signalMessageLog.setMshRole(mshRoleDao.findOrCreate(MSHRole.RECEIVING));
        signalMessageLog.setMessageStatus(messageStatusDao.findOrCreate(MessageStatus.SEND_FAILURE));

        signalMessageLog.setSignalMessage(signal);
        signalMessageLogDao.create(signalMessageLog);

        return userMessageLog;
    }

    private To createTo(String role, String partyId) {
        To to = new To();
        to.setToRole(partyRoleDao.findOrCreateRole(role));
        to.setToPartyId(partyIdDao.findOrCreateParty(partyId, PARTY_ID_TYPE));
        return to;
    }

    private From createFrom(String role, String partyId) {
        From from = new From();
        from.setFromRole(partyRoleDao.findOrCreateRole(role));
        from.setFromPartyId(partyIdDao.findOrCreateParty(partyId, PARTY_ID_TYPE));
        return from;
    }

    @Transactional
    public MessageStatusEntity getMessageStatusEntity(MessageStatus messageStatus) {
        return messageStatusDao.findOrCreate(messageStatus);
    }

    @Transactional
    public MSHRoleEntity getMshRole(MSHRole sending) {
        return mshRoleDao.findOrCreate(sending);
    }

    @Transactional
    public MSHRoleEntity getMshRole(eu.domibus.common.MSHRole sending) {
        return mshRoleDao.findOrCreate(toApiMshRole(sending));
    }

    @Transactional
    public MessageProperty createMessageProperty(String originalSender, String originalSender1, String type) {
        return propertyDao.findOrCreateProperty(originalSender, originalSender1, type);
    }

    @Transactional
    public List<UserMessageLog> getAllUserMessageLogs() {
        return em.createQuery("select uml from UserMessageLog uml", UserMessageLog.class).getResultList();
    }

    @Transactional
    public void clear() {
        final List<UserMessageLogDto> allMessages = userMessageLogDao.getAllMessages();
        deletionService.deleteMessages(allMessages);
    }

    @Transactional
    public void deleteMessages(List<Long> ids) {
        receiptDao.deleteReceipts(ids);
        LOG.info("Delete UserMessage [{}]", ids);

        receiptDao.deleteReceipts(ids);
        userMessageLogDao.deleteMessageLogs(ids);
        signalMessageLogDao.deleteMessageLogs(ids);
        signalMessageDao.deleteMessages(ids);
        userMessageRawEnvelopeDao.deleteMessages(ids);
        userMessageDao.deleteMessages(ids);
    }

    @Transactional
    public void updateUserMessageAndUserMessageLogPrimaryKey(Long oldIdPk, Long newIdPk) {
        Query disableForeignChecksQuery = em.createNativeQuery("SET FOREIGN_KEY_CHECKS = 0;");
        disableForeignChecksQuery.executeUpdate();

        Query userMessageLogQuery = em.createNativeQuery("update TB_USER_MESSAGE_LOG set ID_PK = :NEW_ID_PK where ID_PK = :OLD_ID_PK");
        userMessageLogQuery.setParameter("OLD_ID_PK", oldIdPk);
        userMessageLogQuery.setParameter("NEW_ID_PK", newIdPk);
        userMessageLogQuery.executeUpdate();

        Query userMessageQuery = em.createNativeQuery("update TB_USER_MESSAGE set ID_PK = :NEW_ID_PK where ID_PK = :OLD_ID_PK");
        userMessageQuery.setParameter("OLD_ID_PK", oldIdPk);
        userMessageQuery.setParameter("NEW_ID_PK", newIdPk);
        userMessageQuery.executeUpdate();
    }

    @Transactional
    public void makeMessageFieldOlder(String messageId, String field, int nrMinutesBack) {
        Date date = DateUtils.addMinutes(new Date(), nrMinutesBack * -1);

        em.createQuery("update UserMessageLog set " + field + "=:DATE where userMessage.entityId in (select entityId from UserMessage where messageId=:MESSAGE_ID)")
                .setParameter("MESSAGE_ID", messageId)
                .setParameter("DATE", date)
                .executeUpdate();
    }

    @Transactional
    public UserMessageRaw getUserMessageRaw(long id) {
        UserMessageRaw byReference = userMessageRawEnvelopeDao.findByReference(id);
        byReference.getRawXML();
        return byReference;
    }

    /**
     * Creates a UserMessage with attachments (PartInfo).
     *
     * @param msgId       The message ID
     * @param received    The received date
     * @param mshRole     The MSH role
     * @param status      The message status
     * @param attachments List of attachment content IDs (cid)
     * @return The created UserMessageLog
     */
    @Transactional
    public UserMessageLog createUserMessageWithAttachments(String msgId, Date received, MSHRole mshRole, MessageStatus status, List<String> attachments) {
        return createUserMessageWithConfiguredAttachments(msgId, received, mshRole, status, attachments,
                (partInfo, index) -> partInfo.setLength(1024L * (index + 1)));
    }

    @Transactional
    public UserMessageLog createUserMessageWithAttachments(String msgId,
                                                           Date received,
                                                           eu.domibus.common.MSHRole mshRole,
                                                           eu.domibus.common.MessageStatus status,
                                                           List<String> attachments) {
        return createUserMessageWithAttachments(
                msgId,
                received,
                toApiMshRole(mshRole),
                toApiMessageStatus(status),
                attachments);
    }

    /**
     * Creates a UserMessage with status CREATED (draft message).
     * This simulates a message created via REST plugin that awaits attachments or explicit send.
     *
     * @param msgId    The message ID
     * @param received The received date
     * @return The created UserMessageLog with CREATED status
     */
    @Transactional
    public UserMessageLog createDraftMessage(String msgId, Date received) {
        return createUserMessageAndUserMessageLog(msgId, received, MSHRole.SENDING, MessageStatus.CREATED, "sender1", "recipient1");
    }

    /**
     * Creates a draft message with attachments.
     *
     * @param msgId       The message ID
     * @param received    The received date
     * @param attachments List of attachment content IDs
     * @return The created UserMessageLog with CREATED status and attachments
     */
    @Transactional
    public UserMessageLog createDraftMessageWithAttachments(String msgId, Date received, List<String> attachments) {
        return createUserMessageWithAttachments(msgId, received, MSHRole.SENDING, MessageStatus.CREATED, attachments);
    }

    /**
     * Creates a draft message whose attachments are explicitly not yet uploaded.
     * This models the REST-plugin CREATED state where manual-upload payloads still
     * need to be provided before download becomes available.
     */
    @Transactional
    public UserMessageLog createDraftMessageWithUnavailableAttachments(String msgId, Date received, List<String> attachments) {
        return createUserMessageWithConfiguredAttachments(msgId, received, MSHRole.SENDING, MessageStatus.CREATED, attachments,
                (partInfo, index) -> {
                    partInfo.setType(eu.domibus.api.model.PayloadType.MANUAL_UPLOAD);
                    partInfo.setProcessingState(eu.domibus.api.model.PayloadProcessingState.NOT_STARTED);
                });
    }

    private UserMessageLog createUserMessageWithConfiguredAttachments(String msgId,
                                                                      Date received,
                                                                      MSHRole mshRole,
                                                                      MessageStatus status,
                                                                      List<String> attachments,
                                                                      BiConsumer<PartInfo, Integer> attachmentCustomizer) {
        UserMessageLog userMessageLog = createUserMessageAndUserMessageLog(msgId, received, mshRole, status, "sender1", "recipient1");
        UserMessage userMessage = userMessageLog.getUserMessage();

        for (int i = 0; i < attachments.size(); i++) {
            PartInfo partInfo = createAttachmentPartInfo(userMessage, attachments.get(i));
            attachmentCustomizer.accept(partInfo, i);
            partInfoDao.create(partInfo);
        }

        return userMessageLog;
    }

    private PartInfo createAttachmentPartInfo(UserMessage userMessage, String cid) {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:" + cid);
        partInfo.setUserMessage(userMessage);
        partInfo.setMime("application/octet-stream");
        partInfo.setInBody(false);

        PartProperty mimeTypeProp = partPropertyDao.findOrCreateProperty("MimeType", "application/octet-stream", null);
        partInfo.setPartProperties(new HashSet<>(Arrays.asList(mimeTypeProp)));
        return partInfo;
    }

    private MSHRole toApiMshRole(eu.domibus.common.MSHRole mshRole) {
        return MSHRole.valueOf(mshRole.name());
    }

    private MessageStatus toApiMessageStatus(eu.domibus.common.MessageStatus messageStatus) {
        return MessageStatus.valueOf(messageStatus.name());
    }
}
