package eu.domibus.core.message.retention;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.model.splitandjoin.MessageFragmentEntity;
import eu.domibus.api.model.splitandjoin.MessageGroupEntity;
import eu.domibus.api.model.splitandjoin.MessageHeaderEntity;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.core.message.MessageFragmentDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.ITQuartzService;
import eu.domibus.test.ITTestsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static eu.domibus.api.model.MessageStatus.ACKNOWLEDGED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EARCHIVE_ACTIVE;

/**
 * Reproduction integration test for EDELIVERY-17293:
 * Retention worker fails to delete message in case of split and join.
 */
public class SplitAndJoinRetentionIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SplitAndJoinRetentionIT.class);

    @Autowired
    private ITQuartzService itQuartzService;

    @Autowired
    private ITTestsService itTestsService;

    @Autowired
    protected List<MessageRetentionService> messageRetentionServices;

    @Autowired
    private ConfigurationDAO configurationDAO;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Autowired
    private UserMessageDao userMessageDao;

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    private MessageGroupDao messageGroupDao;

    @Autowired
    private MessageFragmentDao messageFragmentDao;

    @Autowired
    private MshRoleDao mshRoleDao;

    @Autowired
    private eu.domibus.common.MessageDaoTestUtil messageDaoTestUtil;

    private RetentionWorker retentionWorker;

    private final List<String> messagesToClean = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        retentionWorker = new RetentionWorker();
        itQuartzService.initDomibusQuartzJobBean(retentionWorker);

        ReflectionTestUtils.setField(retentionWorker, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(retentionWorker, "messageRetentionServices", messageRetentionServices);
        ReflectionTestUtils.setField(retentionWorker, "configurationDAO", configurationDAO);

        DomibusQuartzStatusService domibusQuartzStatusService = Mockito.mock(DomibusQuartzStatusService.class);
        Mockito.when(domibusQuartzStatusService.isSchedulerRunning(ArgumentMatchers.any())).thenReturn(true);
        ReflectionTestUtils.setField(retentionWorker, "domibusQuartzStatusService", domibusQuartzStatusService);

        uploadPMode(null, "dataset/pmode/PModeTemplate_retention.xml", null);

        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString())).thenReturn(backendConnectorMock);

        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE, false);
        domibusPropertyProvider.setBooleanProperty(DOMIBUS_EARCHIVE_ACTIVE, false);
    }

    @AfterEach
    void tearDown() {
        LOG.info("Cleaning up messages");
        try {
            new TransactionTemplate(transactionManager).execute(status -> {
                em.createQuery("delete from MessageFragmentEntity").executeUpdate();
                em.createQuery("delete from MessageGroupEntity").executeUpdate();
                em.createQuery("delete from MessageHeaderEntity").executeUpdate();
                return null;
            });
        } catch (Exception e) {
            LOG.warn("Could not clean SplitAndJoin entities in tearDown", e);
        }

        for (String msgId : messagesToClean) {
            try {
                itTestsService.deleteAllMessages(msgId);
            } catch (Exception e) {
                LOG.warn("Could not delete message [{}] in tearDown", msgId, e);
            }
        }
        messagesToClean.clear();
    }

    @Test
    void testRetentionOfSplitAndJoinMessages() throws Exception {
        Date expiredDate = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusMinutes(1500).toInstant());

        String sourceMessageId = "source_" + UUID.randomUUID() + "@domibus.eu";
        String fragmentMessageId = "fragment_" + UUID.randomUUID() + "@domibus.eu";
        messagesToClean.add(sourceMessageId);
        messagesToClean.add(fragmentMessageId);

        LOG.info("Creating expired source message [{}]", sourceMessageId);
        UserMessageLog sourceUml = itTestsService.sendMessageWithStatus(ACKNOWLEDGED, sourceMessageId, expiredDate);
        Long sourceEntityId = sourceUml.getEntityId();

        LOG.info("Creating expired fragment message [{}]", fragmentMessageId);
        UserMessageLog fragmentUml = itTestsService.sendMessageWithStatus(ACKNOWLEDGED, fragmentMessageId, expiredDate);
        Long fragmentEntityId = fragmentUml.getEntityId();

        LOG.info("Linking SplitAndJoin entities in DB");
        new TransactionTemplate(transactionManager).execute(status -> {
            UserMessage dbSourceUm = userMessageDao.findByEntityId(sourceEntityId);
            dbSourceUm.setSourceMessage(true);
            userMessageDao.update(dbSourceUm);

            UserMessage dbFragmentUm = userMessageDao.findByEntityId(fragmentEntityId);
            dbFragmentUm.setMessageFragment(true);
            userMessageDao.update(dbFragmentUm);

            MessageHeaderEntity messageHeaderEntity = new MessageHeaderEntity();
            messageHeaderEntity.setBoundary("testBoundary");
            messageHeaderEntity.setStart("<testStart>");
            em.persist(messageHeaderEntity);

            MessageGroupEntity groupEntity = new MessageGroupEntity();
            groupEntity.setGroupId(dbSourceUm.getMessageId());
            groupEntity.setSourceMessage(dbSourceUm);
            groupEntity.setMessageHeaderEntity(messageHeaderEntity);
            groupEntity.setMshRole(mshRoleDao.findByValue(MSHRole.SENDING));
            groupEntity.setFragmentCount(1L);
            groupEntity.setSentFragments(1L);
            messageGroupDao.create(groupEntity);

            MessageFragmentEntity fragmentEntity = new MessageFragmentEntity();
            fragmentEntity.setUserMessage(dbFragmentUm);
            fragmentEntity.setGroup(groupEntity);
            fragmentEntity.setFragmentNumber(1L);
            messageFragmentDao.create(fragmentEntity);

            return null;
        });

        LOG.info("Making messages older so they qualify for retention");
        messageDaoTestUtil.makeMessageFieldOlder(sourceMessageId, "modificationTime", 1500);
        messageDaoTestUtil.makeMessageFieldOlder(fragmentMessageId, "modificationTime", 1500);

        LOG.info("Executing retention worker job");
        retentionWorker.executeJob(null, new Domain("default", "default"));

        em.clear();

        Assertions.assertNull(userMessageLogDao.findByEntityId(sourceEntityId), "Source message log should be deleted");
        Assertions.assertNull(userMessageDao.findByEntityId(sourceEntityId), "Source message should be deleted");
        Assertions.assertNull(userMessageLogDao.findByEntityId(fragmentEntityId), "Fragment message log should be deleted");
        Assertions.assertNull(userMessageDao.findByEntityId(fragmentEntityId), "Fragment message should be deleted");
        Assertions.assertNull(messageGroupDao.findByGroupId(sourceMessageId), "Message group should be deleted");
    }

    @Test
    void testRetentionOfFragmentOnly() throws Exception {
        Date expiredDate = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusMinutes(1500).toInstant());

        String sourceMessageId = "source_" + UUID.randomUUID() + "@domibus.eu";
        String fragmentMessageId = "fragment_" + UUID.randomUUID() + "@domibus.eu";
        messagesToClean.add(sourceMessageId);
        messagesToClean.add(fragmentMessageId);

        UserMessageLog sourceUml = itTestsService.sendMessageWithStatus(ACKNOWLEDGED, sourceMessageId, new Date());
        Long sourceEntityId = sourceUml.getEntityId();

        UserMessageLog fragmentUml = itTestsService.sendMessageWithStatus(ACKNOWLEDGED, fragmentMessageId, expiredDate);
        Long fragmentEntityId = fragmentUml.getEntityId();

        new TransactionTemplate(transactionManager).execute(status -> {
            UserMessage dbSourceUm = userMessageDao.findByEntityId(sourceEntityId);
            dbSourceUm.setSourceMessage(true);
            userMessageDao.update(dbSourceUm);

            UserMessage dbFragmentUm = userMessageDao.findByEntityId(fragmentEntityId);
            dbFragmentUm.setMessageFragment(true);
            userMessageDao.update(dbFragmentUm);

            MessageHeaderEntity messageHeaderEntity = new MessageHeaderEntity();
            messageHeaderEntity.setBoundary("testBoundary");
            messageHeaderEntity.setStart("<testStart>");
            em.persist(messageHeaderEntity);

            MessageGroupEntity groupEntity = new MessageGroupEntity();
            groupEntity.setGroupId(dbSourceUm.getMessageId());
            groupEntity.setSourceMessage(dbSourceUm);
            groupEntity.setMessageHeaderEntity(messageHeaderEntity);
            groupEntity.setMshRole(mshRoleDao.findByValue(MSHRole.SENDING));
            groupEntity.setFragmentCount(1L);
            groupEntity.setSentFragments(1L);
            messageGroupDao.create(groupEntity);

            MessageFragmentEntity fragmentEntity = new MessageFragmentEntity();
            fragmentEntity.setUserMessage(dbFragmentUm);
            fragmentEntity.setGroup(groupEntity);
            fragmentEntity.setFragmentNumber(1L);
            messageFragmentDao.create(fragmentEntity);

            return null;
        });

        // Only make the fragment message older; source message remains active/recent
        messageDaoTestUtil.makeMessageFieldOlder(fragmentMessageId, "modificationTime", 1500);

        retentionWorker.executeJob(null, new Domain("default", "default"));

        em.clear();

        // Fragment message should be deleted cleanly without FK error
        Assertions.assertNull(userMessageLogDao.findByEntityId(fragmentEntityId), "Fragment message log should be deleted");
        Assertions.assertNull(userMessageDao.findByEntityId(fragmentEntityId), "Fragment message should be deleted");

        // Source message and group must still exist
        Assertions.assertNotNull(userMessageLogDao.findByEntityId(sourceEntityId), "Source message log should still exist");
        Assertions.assertNotNull(userMessageDao.findByEntityId(sourceEntityId), "Source message should still exist");
        Assertions.assertNotNull(messageGroupDao.findByGroupId(sourceMessageId), "Message group should still exist");
    }

    @Test
    void testRetentionOfSplitAndJoinWithMultipleFragments() throws Exception {
        Date expiredDate = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusMinutes(1500).toInstant());

        String sourceMessageId = "source_" + UUID.randomUUID() + "@domibus.eu";
        String fragment1Id = "fragment1_" + UUID.randomUUID() + "@domibus.eu";
        String fragment2Id = "fragment2_" + UUID.randomUUID() + "@domibus.eu";
        messagesToClean.add(sourceMessageId);
        messagesToClean.add(fragment1Id);
        messagesToClean.add(fragment2Id);

        UserMessageLog sourceUml = itTestsService.sendMessageWithStatus(ACKNOWLEDGED, sourceMessageId, expiredDate);
        Long sourceEntityId = sourceUml.getEntityId();

        UserMessageLog fragment1Uml = itTestsService.sendMessageWithStatus(ACKNOWLEDGED, fragment1Id, expiredDate);
        Long fragment1EntityId = fragment1Uml.getEntityId();

        UserMessageLog fragment2Uml = itTestsService.sendMessageWithStatus(ACKNOWLEDGED, fragment2Id, expiredDate);
        Long fragment2EntityId = fragment2Uml.getEntityId();

        new TransactionTemplate(transactionManager).execute(status -> {
            UserMessage dbSourceUm = userMessageDao.findByEntityId(sourceEntityId);
            dbSourceUm.setSourceMessage(true);
            userMessageDao.update(dbSourceUm);

            UserMessage dbFragment1Um = userMessageDao.findByEntityId(fragment1EntityId);
            dbFragment1Um.setMessageFragment(true);
            userMessageDao.update(dbFragment1Um);

            UserMessage dbFragment2Um = userMessageDao.findByEntityId(fragment2EntityId);
            dbFragment2Um.setMessageFragment(true);
            userMessageDao.update(dbFragment2Um);

            MessageHeaderEntity messageHeaderEntity = new MessageHeaderEntity();
            messageHeaderEntity.setBoundary("testBoundary");
            messageHeaderEntity.setStart("<testStart>");
            em.persist(messageHeaderEntity);

            MessageGroupEntity groupEntity = new MessageGroupEntity();
            groupEntity.setGroupId(dbSourceUm.getMessageId());
            groupEntity.setSourceMessage(dbSourceUm);
            groupEntity.setMessageHeaderEntity(messageHeaderEntity);
            groupEntity.setMshRole(mshRoleDao.findByValue(MSHRole.SENDING));
            groupEntity.setFragmentCount(2L);
            groupEntity.setSentFragments(2L);
            messageGroupDao.create(groupEntity);

            MessageFragmentEntity fragmentEntity1 = new MessageFragmentEntity();
            fragmentEntity1.setUserMessage(dbFragment1Um);
            fragmentEntity1.setGroup(groupEntity);
            fragmentEntity1.setFragmentNumber(1L);
            messageFragmentDao.create(fragmentEntity1);

            MessageFragmentEntity fragmentEntity2 = new MessageFragmentEntity();
            fragmentEntity2.setUserMessage(dbFragment2Um);
            fragmentEntity2.setGroup(groupEntity);
            fragmentEntity2.setFragmentNumber(2L);
            messageFragmentDao.create(fragmentEntity2);

            return null;
        });

        messageDaoTestUtil.makeMessageFieldOlder(sourceMessageId, "modificationTime", 1500);
        messageDaoTestUtil.makeMessageFieldOlder(fragment1Id, "modificationTime", 1500);
        messageDaoTestUtil.makeMessageFieldOlder(fragment2Id, "modificationTime", 1500);

        retentionWorker.executeJob(null, new Domain("default", "default"));

        em.clear();

        Assertions.assertNull(userMessageLogDao.findByEntityId(sourceEntityId), "Source message log should be deleted");
        Assertions.assertNull(userMessageDao.findByEntityId(sourceEntityId), "Source message should be deleted");
        Assertions.assertNull(userMessageLogDao.findByEntityId(fragment1EntityId), "Fragment 1 log should be deleted");
        Assertions.assertNull(userMessageDao.findByEntityId(fragment1EntityId), "Fragment 1 should be deleted");
        Assertions.assertNull(userMessageLogDao.findByEntityId(fragment2EntityId), "Fragment 2 log should be deleted");
        Assertions.assertNull(userMessageDao.findByEntityId(fragment2EntityId), "Fragment 2 should be deleted");
        Assertions.assertNull(messageGroupDao.findByGroupId(sourceMessageId), "Message group should be deleted");
    }
}
