package eu.domibus.taskexecutor.weblogic;

import commonj.work.WorkManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.mock;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
public class WebLogicTaskExecutorConfigurationTest {

    WebLogicTaskExecutorConfiguration webLogicTaskExecutorConfiguration;

    @BeforeEach
    void setUp() {
        webLogicTaskExecutorConfiguration = new WebLogicTaskExecutorConfiguration();
    }

    @Test
    public void workManagerFactory() {
        WorkManagerFactory workManagerFactory = webLogicTaskExecutorConfiguration.workManagerFactory();
        Assertions.assertEquals(WebLogicTaskExecutorConfiguration.JAVA_COMP_ENV_DOMIBUS_WORK_MANAGER, workManagerFactory.getWorkManagerJndiName());
    }

    @Test
    public void quartzWorkManager() {
        WorkManagerFactory workManagerFactory = webLogicTaskExecutorConfiguration.quartzWorkManager();
        Assertions.assertEquals(WebLogicTaskExecutorConfiguration.JAVA_COMP_ENV_QUARTZ_WORK_MANAGER, workManagerFactory.getWorkManagerJndiName());
    }

    @Test
    public void mshWorkManager() {
        WorkManagerFactory workManagerFactory = webLogicTaskExecutorConfiguration.mshWorkManagerFactory();
        Assertions.assertEquals(WebLogicTaskExecutorConfiguration.JAVA_COMP_ENV_MSH_WORK_MANAGER, workManagerFactory.getWorkManagerJndiName());
    }

    @Test
    public void taskExecutor() {
        WorkManager workManager = mock(WorkManager.class);
        DomibusWorkManagerTaskExecutor domibusWorkManagerTaskExecutor = webLogicTaskExecutorConfiguration.taskExecutor(workManager);
        Assertions.assertEquals(domibusWorkManagerTaskExecutor.workManager, workManager);
    }

    @Test
    public void quartzTaskExecutor() {
        WorkManager workManager = mock(WorkManager.class);
        DomibusWorkManagerTaskExecutor domibusWorkManagerTaskExecutor = webLogicTaskExecutorConfiguration.quartzTaskExecutor(workManager);
        Assertions.assertEquals(domibusWorkManagerTaskExecutor.workManager, workManager);
    }

    @Test
    public void mshTaskExecutor() {
        WorkManager workManager = mock(WorkManager.class);
        DomibusWorkManagerTaskExecutor domibusWorkManagerTaskExecutor = webLogicTaskExecutorConfiguration.mshTaskExecutor(workManager);
        Assertions.assertEquals(domibusWorkManagerTaskExecutor.workManager, workManager);
    }
}
