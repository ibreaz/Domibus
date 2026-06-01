package eu.domibus.taskexecutor.wildfly;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import jakarta.enterprise.concurrent.ManagedExecutorService;

@ExtendWith(MockitoExtension.class)
public class WildFlyTaskExecutorConfigurationTest {
    @InjectMocks
    WildFlyTaskExecutorConfiguration wildFlyTaskExecutorConfiguration;

    @Mock
    ManagedExecutorService managedExecutorService;

    @Test
    public void domibusExecutorService() {
        DomibusExecutorServiceFactory domibusExecutorServiceFactory = wildFlyTaskExecutorConfiguration.domibusExecutorService();
        Assertions.assertEquals(WildFlyTaskExecutorConfiguration.JAVA_JBOSS_EE_CONCURRENCY_EXECUTOR_DOMIBUS_EXECUTOR_SERVICE, domibusExecutorServiceFactory.getExecutorServiceJndiName());
    }

    @Test
    public void mshExecutorService() {
        DomibusExecutorServiceFactory mshExecutorServiceFactory = wildFlyTaskExecutorConfiguration.mshExecutorService();
        Assertions.assertEquals(WildFlyTaskExecutorConfiguration.JAVA_JBOSS_EE_CONCURRENCY_EXECUTOR_MSH_EXECUTOR_SERVICE, mshExecutorServiceFactory.getExecutorServiceJndiName());
    }

    @Test
    public void quartzExecutorService() {
        DomibusExecutorServiceFactory domibusExecutorServiceFactory = wildFlyTaskExecutorConfiguration.quartzExecutorService();
        Assertions.assertEquals(WildFlyTaskExecutorConfiguration.JAVA_JBOSS_EE_CONCURRENCY_EXECUTOR_QUARTZ_EXECUTOR_SERVICE, domibusExecutorServiceFactory.getExecutorServiceJndiName());
    }

    @Test
    public void taskExecutor() {
        DomibusWildFlyTaskExecutor domibusWildFlyTaskExecutor = Mockito.mock(DomibusWildFlyTaskExecutor.class);
        wildFlyTaskExecutorConfiguration.taskExecutor(managedExecutorService);
        Mockito.verify(domibusWildFlyTaskExecutor, Mockito.never()).setExecutorService(managedExecutorService);
    }

    @Test
    public void mshTaskExecutor() {
        DomibusWildFlyTaskExecutor domibusWildFlyTaskExecutor = Mockito.mock(DomibusWildFlyTaskExecutor.class);
        wildFlyTaskExecutorConfiguration.mshTaskExecutor(managedExecutorService);
        Mockito.verify(domibusWildFlyTaskExecutor, Mockito.never()).setExecutorService(managedExecutorService);
    }

    @Test
    public void quartzTaskExecutor() {
        DomibusWildFlyTaskExecutor domibusWildFlyTaskExecutor = Mockito.mock(DomibusWildFlyTaskExecutor.class);
        wildFlyTaskExecutorConfiguration.quartzTaskExecutor(managedExecutorService);
        Mockito.verify(domibusWildFlyTaskExecutor, Mockito.never()).setExecutorService(managedExecutorService);
    }
}
