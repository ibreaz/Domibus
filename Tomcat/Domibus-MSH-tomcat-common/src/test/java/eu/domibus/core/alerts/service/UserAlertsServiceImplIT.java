package eu.domibus.core.alerts.service;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.api.util.DateUtil;
import eu.domibus.core.alerts.configuration.common.AlertConfigurationService;
import eu.domibus.core.alerts.configuration.common.AlertModuleConfiguration;
import eu.domibus.core.alerts.dao.AlertDao;
import eu.domibus.core.alerts.listener.AlertListener;
import eu.domibus.core.alerts.model.common.AlertCriteria;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.persist.Alert;
import eu.domibus.core.user.plugin.AuthenticationDAO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.internal.util.StringUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

class UserAlertsServiceImplIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UserAlertsServiceImplIT.class);

    @Autowired
    private AlertConfigurationService alertConfigurationService;

    @Autowired
    protected AuthenticationDAO authenticationDAO;

    @Autowired
    protected EventService eventService;

    @Autowired
    protected AlertListener alertListener;

    @Autowired
    protected AlertDao alertDao;

    @Autowired
    protected DateUtil dateUtil;

    @Autowired
    @Qualifier("pluginUserAlertsServiceImpl")
    private UserAlertsServiceImpl userAlertsService;

    private AuthenticationEntity authEntityDefaultMinus20d;
    private AuthenticationEntity authEntityMinus100d;
    private AuthenticationEntity authEntityMinus80d;
    private AuthenticationEntity authEntityDefault;
    private AuthenticationEntity authEntity;

    @BeforeEach
    void setup() {
        createUsers();
        for (AuthenticationEntity authenticationEntity : authenticationDAO.findAll()) {
            LOG.info(authenticationEntity.getUserName() + authenticationEntity.getPassword() + authenticationEntity.getPassword());
        }
    }

    private void createUsers() {
        authEntityDefaultMinus20d = getAuthEntity(LocalDateTime.now().minusDays(20), true);
        authenticationDAO.create(authEntityDefaultMinus20d);
        authEntityMinus100d = getAuthEntity(LocalDateTime.now().minusDays(100), false);
        authenticationDAO.create(authEntityMinus100d);
        authEntityMinus80d = getAuthEntity(LocalDateTime.now().minusDays(80), false);
        authenticationDAO.create(authEntityMinus80d);
        authEntityDefault = getAuthEntity(LocalDateTime.now(), true);
        authenticationDAO.create(authEntityDefault);
        authEntity = getAuthEntity(LocalDateTime.now(), false);
        authenticationDAO.create(authEntity);
    }

    @AfterEach
    void tearDown() {
        deleteUsers();
    }

    private void deleteUsers() {
        authenticationDAO.delete(authEntityDefaultMinus20d);
        authenticationDAO.delete(authEntityMinus100d);
        authenticationDAO.delete(authEntityDefault);
        authenticationDAO.delete(authEntity);
    }

    private AuthenticationEntity getAuthEntity(LocalDateTime pwdChangedDate, boolean defaultPassword) {
        AuthenticationEntity authenticationEntity = new AuthenticationEntity();
        authenticationEntity.setAuthRoles("AuthRoles");
        authenticationEntity.setOriginalUser("OriginalUser:defaultPwd:" + defaultPassword + ":pwdChangedDate:" + pwdChangedDate);
        authenticationEntity.setPassword("Password");
        authenticationEntity.setBackend("Backend");
        authenticationEntity.setUserName("UserAlertsServiceImplIT" + UUID.randomUUID());
        authenticationEntity.setDefaultPassword(defaultPassword);
        authenticationEntity.setPasswordChangeDate(pwdChangedDate);

        return authenticationEntity;
    }

    @Test
    void triggerPasswordExpirationEvents2() {
        userAlertsService.triggerPasswordExpirationEvents(() -> false);
        checkAndClean(AlertType.PLUGIN_PASSWORD_IMMINENT_EXPIRATION, 4);
        checkAndClean(AlertType.PLUGIN_PASSWORD_EXPIRED, 2);
    }

    private void checkAndClean(AlertType pluginPasswordImminentExpiration, int expected) {
        List<Alert> alertsImmExp = getAlerts(pluginPasswordImminentExpiration);
        LOG.info(StringUtil.join(alertsImmExp));
        Assertions.assertEquals(expected, alertsImmExp.size());
        alertDao.deleteAll(alertsImmExp);
    }

    private List<Alert> getAlerts(AlertType pluginPasswordImminentExpiration) {
        AlertCriteria ac = new AlertCriteria();
        ac.setCreationTo(new Date());
        ac.setPageSize(10);
        ac.setAsc(false);
        ac.setAlertType(pluginPasswordImminentExpiration);
        ac.setUniqueDynamicDateParameter("EXPIRATION_DATE");
        return alertDao.filterAlerts(ac);
    }

    /**
     * Reproduces EDELIVERY-17336 / EDELIVERY-14938:
     * When AlertConfigurationManager is null (e.g. for alert types without configuration property like AlertType.PLUGIN),
     * AlertConfigurationServiceImpl.getConfiguration(alertType) throws NullPointerException because configurationManager is null.
     */
    @Test
    void getConfiguration_unconfiguredAlertType_shouldNotThrowNPE() {
        AlertModuleConfiguration config = alertConfigurationService.getConfiguration(AlertType.PLUGIN);
        Assertions.assertNotNull(config, "Configuration should be a safe inactive instance rather than throwing NPE");
        Assertions.assertFalse(config.isActive());
    }

    /**
     * Reproduces EDELIVERY-17336 / EDELIVERY-14938:
     * Simulates concurrent Quartz jobs at HH:00 hitting AlertConfigurationServiceImpl across multiple worker threads.
     * When alertConfigurationManagers is a plain unsynchronized HashMap, concurrent access leads to null configurationManager.
     */
    @Test
    void triggerPasswordExpirationEvents_concurrent() throws Exception {
        int threadCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger errorCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int index = i;
            futures.add(executor.submit(() -> {
                try {
                    startLatch.await();
                    AlertType type = (index % 2 == 0)
                            ? AlertType.PLUGIN_PASSWORD_EXPIRED
                            : AlertType.CERT_IMMINENT_EXPIRATION;
                    AlertModuleConfiguration config = alertConfigurationService.getConfiguration(type);
                    if (config == null) {
                        errorCount.incrementAndGet();
                    }
                } catch (NullPointerException npe) {
                    LOG.error("Encountered NPE during concurrent access: ", npe);
                    errorCount.incrementAndGet();
                } catch (Exception ex) {
                    LOG.error("Unexpected exception during concurrent access: ", ex);
                }
            }));
        }

        startLatch.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        Assertions.assertEquals(0, errorCount.get(), "No thread should encounter a NullPointerException or null configuration");
    }
}
