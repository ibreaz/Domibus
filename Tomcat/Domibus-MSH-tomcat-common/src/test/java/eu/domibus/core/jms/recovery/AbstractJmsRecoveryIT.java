package eu.domibus.core.jms.recovery;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.Destination;
import org.apache.activemq.command.ActiveMQQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.concurrent.TimeUnit;

import static eu.domibus.test.common.DomibusMTDomains.ALL_DOMAINS;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Uses the shared application context and domain schemas, with recovery data isolated between tests.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
abstract class AbstractJmsRecoveryIT extends AbstractTomcatTestIT {

    @Autowired
    protected JmsRecoveryPersistenceService jmsRecoveryPersistenceService;

    @Autowired
    protected JmsRecoveryBatchDao jmsRecoveryBatchDao;

    @Autowired
    protected JmsRecoveryCapture jmsRecoveryCapture;

    @Autowired
    protected JmsRecoveryService jmsRecoveryService;

    @Autowired
    protected JmsRecoveryBatchProcessor jmsRecoveryBatchProcessor;

    @Autowired
    protected JmsRecoveryPolicy jmsRecoveryPolicy;

    @Autowired
    protected PlatformTransactionManager platformTransactionManager;

    @Autowired
    private BrokerService brokerService;

    private final Map<Domain, Map<String, String>> originalProperties = new LinkedHashMap<>();

    private final List<ActiveMQQueue> recoveryQueues = new ArrayList<>();

    @BeforeEach
    void prepareRecoveryData() {
        clearRecoveryData();
    }

    @AfterEach
    void restoreRecoveryState() {
        try {
            for (Map.Entry<Domain, Map<String, String>> domainProperties : originalProperties.entrySet()) {
                domainContextProvider.setCurrentDomain(domainProperties.getKey());
                for (Map.Entry<String, String> property : domainProperties.getValue().entrySet()) {
                    domibusPropertyProvider.setProperty(domainProperties.getKey(), property.getKey(), property.getValue(), false);
                }
            }
        } finally {
            originalProperties.clear();
            jmsRecoveryCapture.closeCaptureScope();
            clearRecoveryData();
        }
    }

    protected JmsRecoveryBatch readRecoveryBatch(long id) {
        return inRecoveryTransaction(() -> jmsRecoveryBatchDao.read(id));
    }

    protected ActiveMQQueue createRecoveryQueue(String queueName) throws Exception {
        ActiveMQQueue queue = new ActiveMQQueue(queueName);
        // Production queues are predeclared: the application user can send and receive, but cannot create queues.
        brokerService.getDestination(queue);
        recoveryQueues.add(queue);
        return queue;
    }

    @AfterEach
    void removeRecoveryQueues() throws Exception {
        for (ActiveMQQueue queue : recoveryQueues) {
            Destination destination = brokerService.getDestination(queue);
            // ActiveMQ sends consumer removal asynchronously, even after JmsTemplate.receive has closed it.
            // Wait for broker confirmation; a leaked consumer must still fail rather than be forcibly removed.
            await().atMost(5, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS).untilAsserted(() ->
                    assertTrue(destination.getConsumers().isEmpty(),
                            () -> "Recovery test queue still has active consumers: " + queue + " " + destination.getConsumers()));
            brokerService.removeDestination(queue);
        }
        recoveryQueues.clear();
    }

    protected <T> T inRecoveryTransaction(Supplier<T> action) {
        return new TransactionTemplate(platformTransactionManager).execute(status -> action.get());
    }

    protected void setRecoveryProperty(String name, String value) {
        Domain domain = domainContextProvider.getCurrentDomain();
        Map<String, String> domainProperties = originalProperties.computeIfAbsent(domain, ignored -> new LinkedHashMap<>());
        if (!domainProperties.containsKey(name)) {
            domainProperties.put(name, domibusPropertyProvider.getProperty(domain, name));
        }
        domibusPropertyProvider.setProperty(domain, name, value, false);
    }

    private void clearRecoveryData() {
        try {
            for (Domain domain : ALL_DOMAINS) {
                domainContextProvider.setCurrentDomain(domain);
                inRecoveryTransaction(() -> em.createNativeQuery("delete from TB_JMS_RECOVERY").executeUpdate());
            }
        } finally {
            domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
        }
    }
}
