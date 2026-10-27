package eu.domibus.taskexecutor.wildfly;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import jakarta.enterprise.concurrent.ManagedExecutorService;
import javax.naming.InitialContext;
import javax.naming.NamingException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 */
@SuppressWarnings("unused")
@ExtendWith(MockitoExtension.class)
public class DomibusExecutorServiceFactoryTest {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusExecutorServiceFactoryTest.class);

    @InjectMocks
    DomibusExecutorServiceFactory domibusExecutorServiceFactory;

    @Mock
    ManagedExecutorService managedExecutorService;

    @Test
    public void testGetObjectWithGlobalExecutorService() throws Exception {
        DomibusExecutorServiceFactory spyFactory = Mockito.spy(domibusExecutorServiceFactory);
        Mockito.doReturn(managedExecutorService).when(spyFactory).getGlobalExecutorService();
        ManagedExecutorService returnedExecutorService = spyFactory.getObject();
        assertSame(managedExecutorService, returnedExecutorService);
    }

    @Test
    public void testGetObjectWithDefaultExecutorService() throws Exception {
        DomibusExecutorServiceFactory spyFactory = Mockito.spy(domibusExecutorServiceFactory);
        Mockito.doReturn(null).when(spyFactory).getGlobalExecutorService();
        Mockito.doReturn(managedExecutorService).when(spyFactory).getDefaultExecutorService();
        ManagedExecutorService returnedExecutorService = spyFactory.getObject();
        Mockito.verify(spyFactory).getDefaultExecutorService();
        assertSame(managedExecutorService, returnedExecutorService);
    }

    @Test
    public void testGetObjectWithNoExecutorService() throws Exception {
        DomibusExecutorServiceFactory spyFactory = Mockito.spy(domibusExecutorServiceFactory);
        Mockito.doReturn(null).when(spyFactory).getGlobalExecutorService();
        Mockito.doReturn(null).when(spyFactory).getDefaultExecutorService();
        ManagedExecutorService returnedExecutorService = spyFactory.getObject();
        Mockito.verify(spyFactory).getGlobalExecutorService();
        Mockito.verify(spyFactory).getDefaultExecutorService();
        assertNull(returnedExecutorService);
    }

    @Test
    public void testLookupExecutorService() throws Exception {
        DomibusExecutorServiceFactory spyFactory = Mockito.spy(domibusExecutorServiceFactory);
        String jndiName = "myname";
        Mockito.doReturn(managedExecutorService).when(spyFactory).lookupExecutorService(jndiName);
        ManagedExecutorService returnedExecutorService = spyFactory.lookupExecutorService(jndiName);
        assertSame(managedExecutorService, returnedExecutorService);
    }

    @Test
    public void testLookupWorkManagerWhenLookupExceptionIsRaised() throws Exception {
        DomibusExecutorServiceFactory spyFactory = Mockito.spy(domibusExecutorServiceFactory);
        String jndiName = "myname";
        Mockito.doReturn(null).when(spyFactory).lookupExecutorService(jndiName);
        ManagedExecutorService returnedExecutorService = spyFactory.lookupExecutorService(jndiName);
        assertNull(returnedExecutorService);
    }

    @Test
    public void testGetDefaultExecutorService() {
        DomibusExecutorServiceFactory spyFactory = Mockito.spy(domibusExecutorServiceFactory);
        Mockito.doReturn(managedExecutorService).when(spyFactory).lookupExecutorService(DomibusExecutorServiceFactory.DEFAULT_EXECUTOR_SERVICE);
        ManagedExecutorService returnedExecutorService = spyFactory.getDefaultExecutorService();
        Mockito.verify(spyFactory).lookupExecutorService(DomibusExecutorServiceFactory.DEFAULT_EXECUTOR_SERVICE);
        assertSame(managedExecutorService, returnedExecutorService);
    }

    @Test
    public void testGetGlobalWorkManager() {
        DomibusExecutorServiceFactory spyFactory = Mockito.spy(domibusExecutorServiceFactory);
        String executorServiceJndi = "myjndi";
        spyFactory.setExecutorServiceJndiName(executorServiceJndi);
        Mockito.doReturn(managedExecutorService).when(spyFactory).lookupExecutorService(executorServiceJndi);
        ManagedExecutorService returnedExecutorService = spyFactory.getGlobalExecutorService();
        Mockito.verify(spyFactory).lookupExecutorService(executorServiceJndi);
        assertSame(managedExecutorService, returnedExecutorService);
    }
}
