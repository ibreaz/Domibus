package eu.domibus.taskexecutor.weblogic;

import commonj.work.WorkManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.naming.InitialContext;
import javax.naming.NamingException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 */
@ExtendWith(MockitoExtension.class)
public class WorkManagerFactoryTest {

    WorkManagerFactory workManagerFactory;

    @Mock
    WorkManager workManager;

    @BeforeEach
    void setUp() {
        workManagerFactory = Mockito.spy(new WorkManagerFactory());
    }

    @Test
    public void testGetObjectWithGlobalWorkManager() throws Exception {
        doReturn(workManager).when(workManagerFactory).getGlobalWorkManager();
        final WorkManager returnedWorkManager = workManagerFactory.getObject();
        assertSame(workManager, returnedWorkManager);
        verify(workManagerFactory).getGlobalWorkManager();
    }

    @Test
    public void testGetObjectWithDefaultWorkManager() throws Exception {
        doReturn(null).when(workManagerFactory).getGlobalWorkManager();
        doReturn(workManager).when(workManagerFactory).getDefaultWorkManager();
        final WorkManager returnedWorkManager = workManagerFactory.getObject();
        verify(workManagerFactory).getDefaultWorkManager();
        assertSame(workManager, returnedWorkManager);
    }

    @Test
    public void testGetObjectWithNoWorkManager() throws Exception {
        doReturn(null).when(workManagerFactory).getGlobalWorkManager();
        doReturn(null).when(workManagerFactory).getDefaultWorkManager();
        final WorkManager returnedWorkManager = workManagerFactory.getObject();
        verify(workManagerFactory).getGlobalWorkManager();
        verify(workManagerFactory).getDefaultWorkManager();
        assertNull(returnedWorkManager);
    }

    @Test
    public void testLookupWorkManager() throws Exception {
        final String jndiName = "myname";
        try (var mocked = Mockito.mockStatic(InitialContext.class)) {
            mocked.when(() -> InitialContext.doLookup(jndiName)).thenReturn(workManager);
            final WorkManager returnedWorkManager = workManagerFactory.lookupWorkManager(jndiName);
            assertSame(workManager, returnedWorkManager);
        }
    }

    @Test
    public void testLookupWorkManagerWhenLookupExceptionIsRaised() throws Exception {
        final String jndiName = "myname";
        try (var mocked = Mockito.mockStatic(InitialContext.class)) {
            mocked.when(() -> InitialContext.doLookup(jndiName)).thenThrow(new NamingException());
            final WorkManager returnedWorkManager = workManagerFactory.lookupWorkManager(jndiName);
            assertNull(returnedWorkManager);
        }
    }

    @Test
    public void testGetDefaultWorkManager() {
        doReturn(workManager).when(workManagerFactory).lookupWorkManager(WorkManagerFactory.DEFAULT_WORK_MANAGER);
        final WorkManager returnedWorkManager = workManagerFactory.getDefaultWorkManager();
        verify(workManagerFactory).lookupWorkManager(WorkManagerFactory.DEFAULT_WORK_MANAGER);
        assertSame(workManager, returnedWorkManager);
    }

    @Test
    public void testGetGlobalWorkManager() {
        final String workManagerJndiName = "myjndi";
        workManagerFactory.setWorkManagerJndiName(workManagerJndiName);
        doReturn(workManager).when(workManagerFactory).lookupWorkManager(workManagerJndiName);
        final WorkManager returnedWorkManager = workManagerFactory.getGlobalWorkManager();
        verify(workManagerFactory).lookupWorkManager(workManagerJndiName);
        assertSame(workManager, returnedWorkManager);
    }
}
