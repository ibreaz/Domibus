package eu.domibus.core.multitenancy;

import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.core.multitenancy.dao.UserDomainDao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserDomainServiceMultiDomainImplTest {

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Mock
    protected UserDomainDao userDomainDao;

    @Mock
    protected DomibusLocalCacheService domibusLocalCacheService;

    @Mock
    protected AuthUtils authUtils;

    @InjectMocks
    UserDomainServiceMultiDomainImpl userDomainServiceMultiDomainImpl;

    @Captor
    ArgumentCaptor argCaptor;

    @Test
    public void testGetDomainForUser() throws Exception {
        String user = "user1";
        String domain = "domain1";
        when(userDomainDao.findDomain(user)).thenReturn(domain);

        String mockResult = userDomainServiceMultiDomainImpl.getDomainForUser(user);
        String result = mockExecutorSubmit();

        assertEquals(result, domain);
    }

    @Test
    public void testGetPreferredDomainForUser() throws Exception {
        String user = "user1";
        String domain = "domain1";
        when(userDomainDao.findPreferredDomain(user)).thenReturn(domain);

        String mockResult = userDomainServiceMultiDomainImpl.getPreferredDomainForUser(user);
        String result = mockExecutorSubmit();

        assertEquals(result, domain);
    }

    @Test
    public void setDomainForUser() {
        String user = "user1";
        String domainCode = "domain1";

        UserDomainServiceMultiDomainImpl spyService = spy(userDomainServiceMultiDomainImpl);

        spyService.setDomainForUser(user, domainCode);

        // the lambda identity cannot be matched, so capture and run it instead
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(spyService).executeInContext(runnableCaptor.capture());
        runnableCaptor.getValue().run();
        verify(userDomainDao).updateOrCreateUserDomain(user, domainCode);
    }

    @Test
    public void setPreferredDomainForUser() {
        String user = "user1";
        String domainCode = "domain1";

        UserDomainServiceMultiDomainImpl spyService = spy(userDomainServiceMultiDomainImpl);

        spyService.setPreferredDomainForUser(user, domainCode);

        // the lambda identity cannot be matched, so capture and run it instead
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(spyService).executeInContext(runnableCaptor.capture());
        runnableCaptor.getValue().run();
        verify(userDomainDao).updateOrCreateUserPreferredDomain(user, domainCode);
    }

    private <T> T mockExecutorSubmit() throws Exception {
        Mockito.verify(domainTaskExecutor).submit((Callable) argCaptor.capture());
        Callable<T> callable = (Callable<T>) argCaptor.getValue();
        return callable.call();
    }

}
