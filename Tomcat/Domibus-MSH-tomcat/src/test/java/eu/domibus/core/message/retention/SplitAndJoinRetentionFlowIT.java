package eu.domibus.core.message.retention;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.model.splitandjoin.MessageHeaderEntity;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.core.ebms3.sender.MessageSenderListener;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.UserMessageLogDefaultService;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.message.splitandjoin.SplitAndJoinService;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitResult;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.ITQuartzService;
import eu.domibus.test.ITTestsService;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SoapSampleUtil;
import eu.domibus.test.common.SubmissionUtil;
import javax.activation.DataHandler;
import javax.mail.util.ByteArrayDataSource;
import javax.xml.soap.SOAPMessage;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVE_ACTIVE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_STORAGE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * Reproduces EDELIVERY-17293 through the production Split & Join creation flow.
 */
class SplitAndJoinRetentionFlowIT extends AbstractTomcatTestIT {

    private static final String PMODE = "dataset/pmode/PModeTemplate_split_and_join_retention.xml";
    private static final String CONTENT_TYPE = "text/xml";
    private static final int RETENTION_AGE_MINUTES = 1500;

    @TempDir
    private Path payloadStorageDirectory;

    @Autowired
    private ITQuartzService itQuartzService;

    @Autowired
    private ITTestsService itTestsService;

    @Autowired
    private List<MessageRetentionService> messageRetentionServices;

    @Autowired
    private ConfigurationDAO configurationDAO;

    @Autowired
    private DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private MessageSenderListener messageSenderListener;

    @Autowired
    private MSHDispatcher mshDispatcher;

    @Autowired
    private SplitAndJoinService splitAndJoinService;

    @Autowired
    private MessageGroupDao messageGroupDao;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    private UserMessageLogDefaultService userMessageLogService;

    @Autowired
    private MessageDaoTestUtil messageDaoTestUtil;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<String> messageIdsToClean = new ArrayList<>();

    private RetentionWorker retentionWorker;
    private Object originalJmsManager;
    private Long messageGroupEntityId;
    private Long messageHeaderEntityId;
    private Boolean originalDomainDeletePayloadOnSuccess;
    private Boolean originalDeletePayloadOnSuccess;
    private Boolean originalDomainEArchiveActive;
    private Boolean originalEArchiveActive;
    private String originalAttachmentStorageLocation;

    @BeforeEach
    void setUp() throws Exception {
        uploadPMode(null, PMODE, null);
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);

        originalDomainDeletePayloadOnSuccess = domibusPropertyProvider.getBooleanProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD);
        originalDeletePayloadOnSuccess = domibusPropertyProvider.getBooleanProperty(DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD);
        originalDomainEArchiveActive = domibusPropertyProvider.getBooleanProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE);
        originalEArchiveActive = domibusPropertyProvider.getBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE);
        originalAttachmentStorageLocation = domibusPropertyProvider.getProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION);

        domibusPropertyProvider.setProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, payloadStorageDirectory.toString());
        domibusPropertyProvider.setBooleanProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, false);
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, false);
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE, false);
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE, false);

        retentionWorker = new RetentionWorker();
        itQuartzService.initDomibusQuartzJobBean(retentionWorker);
        ReflectionTestUtils.setField(retentionWorker, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(retentionWorker, "messageRetentionServices", messageRetentionServices);
        ReflectionTestUtils.setField(retentionWorker, "configurationDAO", configurationDAO);

        DomibusQuartzStatusService quartzStatusService = Mockito.mock(DomibusQuartzStatusService.class);
        Mockito.when(quartzStatusService.isSchedulerRunning(ArgumentMatchers.any())).thenReturn(true);
        ReflectionTestUtils.setField(retentionWorker, "domibusQuartzStatusService", quartzStatusService);

        originalJmsManager = itTestsService.prepareMocksForSendingMessage(
                "validAS4Response.xml", "split-and-join-retention", ReliabilityChecker.CheckResult.OK);
        itTestsService.resetBackJmsManager(originalJmsManager);
        originalJmsManager = null;

        Mockito.when(mshDispatcher.dispatch(
                        ArgumentMatchers.isA(SOAPMessage.class),
                        ArgumentMatchers.anyString(),
                        ArgumentMatchers.anyBoolean(),
                        ArgumentMatchers.any(),
                        ArgumentMatchers.any(),
                        ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> soapSampleUtil.createSOAPMessage(
                        "validAS4Response.xml", UUID.randomUUID().toString()));

        doAnswer(invocation -> {
            UserMessage sourceMessage = invocation.getArgument(0);
            SOAPMessage sourceSoapMessage = invocation.getArgument(1);
            persistAndSplitSourceMessage(sourceMessage, sourceSoapMessage);
            return null;
        }).when(mshDispatcher).dispatchLocal(any(UserMessage.class), any(SOAPMessage.class), any());
    }

    @AfterEach
    void tearDown() {
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
        if (originalJmsManager != null) {
            itTestsService.resetBackJmsManager(originalJmsManager);
        }

        cleanSplitAndJoinRelations();
        for (String messageId : messageIdsToClean) {
            itTestsService.deleteAllMessages(messageId);
        }

        domibusPropertyProvider.setBooleanProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, originalDomainDeletePayloadOnSuccess);
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_SEND_MESSAGE_SUCCESS_DELETE_PAYLOAD, originalDeletePayloadOnSuccess);
        domibusPropertyProvider.setBooleanProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE, originalDomainEArchiveActive);
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE, originalEArchiveActive);
        domibusPropertyProvider.setProperty(
                DomainService.DEFAULT_DOMAIN, DOMIBUS_ATTACHMENT_STORAGE_LOCATION, originalAttachmentStorageLocation);
    }

    @Test
    void retentionDeletesSuccessfullySentSplitAndJoinMessage() throws Exception {
        SplitAndJoinMessage splitAndJoinMessage = createSuccessfullySentSplitAndJoinMessage();

        messageDaoTestUtil.makeMessageFieldOlder(
                splitAndJoinMessage.sourceMessageId(), "modificationTime", RETENTION_AGE_MINUTES);
        splitAndJoinMessage.fragments().forEach(fragment -> messageDaoTestUtil.makeMessageFieldOlder(
                fragment.getMessageId(), "modificationTime", RETENTION_AGE_MINUTES));

        retentionWorker.executeJob(null, DomainService.DEFAULT_DOMAIN);
        em.clear();

        assertSplitAndJoinMessageDeleted(splitAndJoinMessage);
    }

    @Test
    void retentionDeletesWholeSplitAndJoinMessageWhenOnlySourceIsSelected() throws Exception {
        SplitAndJoinMessage splitAndJoinMessage = createSuccessfullySentSplitAndJoinMessage();

        messageDaoTestUtil.makeMessageFieldOlder(
                splitAndJoinMessage.sourceMessageId(), "modificationTime", RETENTION_AGE_MINUTES);

        retentionWorker.executeJob(null, DomainService.DEFAULT_DOMAIN);
        em.clear();

        assertSplitAndJoinMessageDeleted(splitAndJoinMessage);
    }

    private SplitAndJoinMessage createSuccessfullySentSplitAndJoinMessage() throws Exception {
        String sourceMessageId = "split-retention-" + UUID.randomUUID() + "@domibus.eu";
        messageIdsToClean.add(sourceMessageId);

        Submission submission = createLargeSubmission(sourceMessageId);
        MessageSubmitResult submitResult = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME);
        Long sourceMessageEntityId = submitResult.getMessageEntityId();
        messageSenderListener.onMessage(itTestsService.getActiveMQTextMessage(
                DomainService.DEFAULT_DOMAIN.getCode(), sourceMessageEntityId.toString(), sourceMessageId));
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);

        await().pollInSameThread().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            MessageGroupEntity group = messageGroupDao.findByGroupId(sourceMessageId);
            assertNotNull(group);
            assertEquals(3L, group.getFragmentCount());
        });

        List<UserMessage> fragments = userMessageDao.findUserMessageByGroupId(sourceMessageId, MSHRole.SENDING);
        assertEquals(3, fragments.size());
        fragments.forEach(fragment -> messageIdsToClean.add(fragment.getMessageId()));
        fragments.forEach(fragment -> messageSenderListener.onMessage(itTestsService.getActiveMQTextMessage(
                DomainService.DEFAULT_DOMAIN.getCode(), Long.toString(fragment.getEntityId()), fragment.getMessageId())));
        domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);

        await().pollInSameThread().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            assertEquals(3L, messageGroupDao.findByGroupId(sourceMessageId).getSentFragments());
            fragments.forEach(fragment -> assertEquals(
                        MessageStatus.ACKNOWLEDGED,
                        userMessageLogDao.findByEntityId(fragment.getEntityId()).getMessageStatus()));
        });

        acknowledgeSourceMessage(sourceMessageEntityId);

        MessageGroupEntity group = messageGroupDao.findByGroupIdWithMessageHeader(sourceMessageId);
        messageGroupEntityId = group.getEntityId();
        messageHeaderEntityId = group.getMessageHeaderEntity().getEntityId();
        return new SplitAndJoinMessage(sourceMessageId, sourceMessageEntityId, fragments, messageHeaderEntityId);
    }

    private void assertSplitAndJoinMessageDeleted(SplitAndJoinMessage splitAndJoinMessage) {
        assertNull(userMessageDao.findByEntityId(splitAndJoinMessage.sourceMessageEntityId()));
        splitAndJoinMessage.fragments().forEach(fragment -> assertNull(userMessageDao.findByEntityId(fragment.getEntityId())));
        assertNull(messageGroupDao.findByGroupId(splitAndJoinMessage.sourceMessageId()));
        assertNull(em.find(MessageHeaderEntity.class, splitAndJoinMessage.messageHeaderEntityId()));
        assertTrue(messageIdsToClean.stream().allMatch(messageId -> userMessageLogDao.findByMessageId(messageId) == null));
    }

    private Submission createLargeSubmission(String messageId) {
        Submission submission = submissionUtil.createSubmission(messageId);
        Submission.Payload originalPayload = submission.getPayloads().iterator().next();

        byte[] payload = ("<root>" + StringUtils.repeat("x", 2 * 1024 * 1024) + "</root>").getBytes(UTF_8);
        DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(payload, CONTENT_TYPE));
        Submission.Payload largePayload = new Submission.Payload(
                SubmissionUtil.PAYLOAD_ID,
                dataHandler,
                originalPayload.getPayloadProperties(),
                false,
                null,
                null);

        submission.getPayloads().clear();
        submission.addPayload(largePayload);
        return submission;
    }

    private void persistAndSplitSourceMessage(UserMessage sourceMessage, SOAPMessage sourceSoapMessage) throws Exception {
        sourceSoapMessage.saveChanges();
        String contentType = sourceSoapMessage.getMimeHeaders().getHeader("Content-Type")[0];
        Path sourceFile = Files.createTempFile("split-and-join-retention-", ".mime");
        try (OutputStream outputStream = Files.newOutputStream(sourceFile)) {
            sourceSoapMessage.writeTo(outputStream);
        }

        try {
            splitAndJoinService.createUserFragmentsFromSourceFile(
                    sourceFile.toString(), sourceSoapMessage, sourceMessage, contentType, false);
        } finally {
            Files.deleteIfExists(sourceFile);
        }
    }

    private void acknowledgeSourceMessage(Long sourceMessageEntityId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            UserMessage sourceMessage = userMessageDao.findByEntityId(sourceMessageEntityId);
            UserMessageLog sourceMessageLog = userMessageLogDao.findByEntityId(sourceMessageEntityId);
            userMessageLogService.setMessageAsAcknowledged(sourceMessage, sourceMessageLog);
        });
    }

    private void cleanSplitAndJoinRelations() {
        if (messageGroupEntityId == null) {
            return;
        }
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            em.createQuery("delete from MessageFragmentEntity mf where mf.group.entityId = :GROUP_ID")
                    .setParameter("GROUP_ID", messageGroupEntityId)
                    .executeUpdate();
            em.createQuery("delete from MessageGroupEntity gr where gr.entityId = :GROUP_ID")
                    .setParameter("GROUP_ID", messageGroupEntityId)
                    .executeUpdate();
            if (messageHeaderEntityId != null) {
                em.createQuery("delete from MessageHeaderEntity mh where mh.entityId = :HEADER_ID")
                        .setParameter("HEADER_ID", messageHeaderEntityId)
                        .executeUpdate();
            }
        });
    }

    private static final class SplitAndJoinMessage {
        private final String sourceMessageId;
        private final Long sourceMessageEntityId;
        private final List<UserMessage> fragments;
        private final Long messageHeaderEntityId;

        private SplitAndJoinMessage(String sourceMessageId,
                                    Long sourceMessageEntityId,
                                    List<UserMessage> fragments,
                                    Long messageHeaderEntityId) {
            this.sourceMessageId = sourceMessageId;
            this.sourceMessageEntityId = sourceMessageEntityId;
            this.fragments = fragments;
            this.messageHeaderEntityId = messageHeaderEntityId;
        }

        private String sourceMessageId() {
            return sourceMessageId;
        }

        private Long sourceMessageEntityId() {
            return sourceMessageEntityId;
        }

        private List<UserMessage> fragments() {
            return fragments;
        }

        private Long messageHeaderEntityId() {
            return messageHeaderEntityId;
        }
    }
}
