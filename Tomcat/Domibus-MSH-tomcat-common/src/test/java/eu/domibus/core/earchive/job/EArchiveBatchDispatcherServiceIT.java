package eu.domibus.core.earchive.job;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.earchive.EArchiveBatchStatus;
import eu.domibus.api.earchive.EArchiveRequestType;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.JPAConstants;
import eu.domibus.core.earchive.EArchiveBatchDao;
import eu.domibus.api.earchive.EArchiveBatchEntity;
import eu.domibus.api.earchive.EArchiveBatchUserMessage;
import eu.domibus.core.earchive.EArchiveBatchUserMessageDao;
import eu.domibus.core.earchive.EArchiveBatchStart;
import eu.domibus.core.ebms3.receiver.MSHWebservice;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.test.ITTestsService;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import jakarta.jms.Queue;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * @author François Gautier
 * @since 5.0
 */
@Transactional
public class EArchiveBatchDispatcherServiceIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(EArchiveBatchDispatcherServiceIT.class);

    JMSManager jmsManager;

    @Autowired
    EArchiveBatchDispatcherService eArchiveBatchDispatcherService;

    @Autowired
    protected MSHWebservice mshWebserviceTest;

    @Autowired
    protected SoapSampleUtil soapSampleUtil;

    @Autowired
    protected DomainService domainService;

    @Autowired
    ITTestsService itTestsService;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private BackendConnectorProvider backendConnectorProvider;

    @PersistenceContext(unitName = JPAConstants.PERSISTENCE_UNIT_NAME)
    protected EntityManager em;

    private Domain domain;

    private boolean jmsManagerTriggered = false;
    private int userMessageFound = 0;
    private String messageId1;

    @Autowired
    private UserMessageLogDao userMessageLogDao;
    @Autowired
    private EArchiveBatchDao userMessageDao;
    @Autowired
    private EArchiveBatchUserMessageDao eArchiveBatchUserMessageDao;

    @Autowired
    private EArchivingJobService eArchivingJobService;

    @BeforeEach
    public void setUp() throws Exception {
        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString()))
                .thenReturn(backendConnectorMock);
        domain = new Domain("default", "default");
        uploadPMode(SERVICE_PORT);

        messageId1 = UUID.randomUUID().toString();

        itTestsService.receiveMessage("SOAPMessage4.xml", messageId1);

        domibusPropertyProvider.setProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_STORAGE_LOCATION, "/tmp/earchive");
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_ACTIVE, true);
        domibusPropertyProvider.setBooleanProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_ALERT_EARCHIVING_MSG_NON_FINAL_ACTIVE, false);
        domibusPropertyProvider.setLongProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_BATCH_SIZE, 1L);
        domibusPropertyProvider.setLongProperty(DomainService.DEFAULT_DOMAIN, DOMIBUS_EARCHIVE_BATCH_RETRY_TIMEOUT, 0L);
        jmsManager = new JMSManagerImpl() {
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                jmsManagerTriggered = true;
            }
        };
    }


    @Test
    public void startBatch() {
        Object saveField = ReflectionTestUtils.getField(eArchiveBatchDispatcherService, "jmsManager");

        try {
            ReflectionTestUtils.setField(eArchiveBatchDispatcherService, "jmsManager", jmsManager);


            eArchiveBatchDispatcherService.startBatch(domain, EArchiveRequestType.CONTINUOUS, () -> false);
            Assertions.assertTrue(jmsManagerTriggered);

            jmsManagerTriggered = false;

            UserMessageLog byMessageId = userMessageLogDao.findByMessageId(messageId1, MSHRole.RECEIVING);
            byMessageId.setExported(null);
            //All UserMessageLog are now available for archiving again
            eArchiveBatchDispatcherService.startBatch(domain, EArchiveRequestType.SANITIZER, () -> false);
            //Only 1 new batch created because START_DATE of continuous forbid the sanitizer to pick up the last message
            List<EArchiveBatchEntity> batchesByStatus = userMessageDao.findByStatusExcludingDeleted(Arrays.asList(EArchiveBatchStatus.values()), 10000);
            for (EArchiveBatchEntity byStatus : batchesByStatus) {
                List<EArchiveBatchUserMessage> batchMessageList = eArchiveBatchUserMessageDao.getBatchMessageList(byStatus.getEntityId(), 0, 1000);
                for (EArchiveBatchUserMessage eArchiveBatchUserMessage : batchMessageList) {
                    if (StringUtils.equals(eArchiveBatchUserMessage.getMessageId(), messageId1)) {
                        LOG.info(eArchiveBatchUserMessage.toString());
                        userMessageFound++;
                    }
                }
            }
            Assertions.assertEquals(1, userMessageFound);
        } finally {
            //put the real manager back
            ReflectionTestUtils.setField(eArchiveBatchDispatcherService, "jmsManager", saveField);
        }

    }

    @Test
    public void shutdownSkipsEmptyBatchFallback() {
        Object originalJmsManager = ReflectionTestUtils.getField(eArchiveBatchDispatcherService, "jmsManager");
        String originalExportEmpty = domibusPropertyProvider.getProperty(domain, DOMIBUS_EARCHIVE_EXPORT_EMPTY);
        List<EArchiveBatchStatus> statuses = Arrays.asList(EArchiveBatchStatus.values());
        List<EArchiveBatchEntity> batchesBeforeShutdown = userMessageDao.findByStatusIncludingDeleted(statuses, 10000);
        try {
            domibusPropertyProvider.setBooleanProperty(domain, DOMIBUS_EARCHIVE_EXPORT_EMPTY, true);
            ReflectionTestUtils.setField(eArchiveBatchDispatcherService, "jmsManager", jmsManager);

            eArchiveBatchDispatcherService.startBatch(domain, EArchiveRequestType.CONTINUOUS, () -> true);

            em.flush();
            List<EArchiveBatchEntity> batchesAfterShutdown = userMessageDao.findByStatusIncludingDeleted(statuses, 10000);
            Assertions.assertFalse(jmsManagerTriggered, "Shutdown must not enqueue an empty fallback batch");
            Assertions.assertEquals(batchesBeforeShutdown.size(), batchesAfterShutdown.size());
        } finally {
            ReflectionTestUtils.setField(eArchiveBatchDispatcherService, "jmsManager", originalJmsManager);
            domibusPropertyProvider.setProperty(domain, DOMIBUS_EARCHIVE_EXPORT_EMPTY, originalExportEmpty);
        }
    }

    @Test
    public void shutdownPreservesProgressForCompletedBatch() {
        EArchiveBatchStart initialBatchStart = eArchivingJobService.getStartDate(EArchiveRequestType.CONTINUOUS);
        Long initialLastEntityId = initialBatchStart.getLastPkUserMessage();
        AtomicBoolean stopping = new AtomicBoolean();
        AtomicReference<String> createdBatchId = new AtomicReference<>();
        JMSManager stoppingJmsManager = new JMSManagerImpl() {
            @Override
            public void sendMessageToQueue(JmsMessage message, Queue destination) {
                Assertions.assertNull(createdBatchId.get(), "No second batch should start after the stop request");
                String batchId = message.getProperties().get(MessageConstants.BATCH_ID);
                createdBatchId.set(batchId);
                stopping.set(true);
            }
        };
        Object originalJmsManager = ReflectionTestUtils.getField(eArchiveBatchDispatcherService, "jmsManager");
        try {
            ReflectionTestUtils.setField(eArchiveBatchDispatcherService, "jmsManager", stoppingJmsManager);

            eArchiveBatchDispatcherService.startBatch(domain, EArchiveRequestType.CONTINUOUS, stopping::get);

            em.flush();
            Assertions.assertNotNull(createdBatchId.get());
            EArchiveBatchEntity completedBatch = userMessageDao.findEArchiveBatchByBatchId(createdBatchId.get());
            EArchiveBatchStart batchStart = eArchivingJobService.getStartDate(EArchiveRequestType.CONTINUOUS);
            Assertions.assertTrue(completedBatch.getLastPkUserMessage() > initialLastEntityId,
                    "A completed message batch must advance the cursor; an empty fallback does not exercise finalization");
            Assertions.assertEquals(completedBatch.getLastPkUserMessage(), batchStart.getLastPkUserMessage(),
                    "Stopping must retain progress for a batch already persisted and enqueued");
        } finally {
            ReflectionTestUtils.setField(eArchiveBatchDispatcherService, "jmsManager", originalJmsManager);
        }
    }
}
