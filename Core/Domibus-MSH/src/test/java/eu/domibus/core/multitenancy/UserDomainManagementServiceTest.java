package eu.domibus.core.multitenancy;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.core.multitenancy.dao.UserDomainDao;
import eu.domibus.core.user.plugin.AuthenticationDAO;
import eu.domibus.core.user.ui.User;
import eu.domibus.core.user.ui.UserDao;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import static java.util.Arrays.asList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @version 5.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserDomainManagementServiceTest {

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Mock
    protected UserDomainDao userDomainDao;
    @Mock

    protected DomibusLocalCacheService domibusLocalCacheService;
    @Mock
    private AuthenticationDAO authenticationDAO;
    @Mock
    private UserDao userDao;
    @InjectMocks
    UserDomainManagementService userDomainManagementService;
    private Domain domain;


    @BeforeEach
    public void setUp() throws Exception {
        domain = new Domain("red", "Red");
    }

    @Test
    public void addDomain() {
        ReflectionTestUtils.setField(userDomainManagementService, "domainTaskExecutor", new DomibusTaskExecutorTestImpl());
        when(authenticationDAO.findAll()).thenReturn(asList(getPluginUser("pluginUser1"),
                getPluginUser("pluginUser2")));
        when(userDao.listUsers()).thenReturn(asList(getUser("user1"), getUser("user2")));
        userDomainManagementService.onDomainAdded(domain);
        verify(userDomainDao).updateOrCreateUserDomain("pluginUser1", domain.getCode());
        verify(userDomainDao).updateOrCreateUserDomain("pluginUser2", domain.getCode());
        verify(userDomainDao).updateOrCreateUserDomain("user1", domain.getCode());
        verify(userDomainDao).updateOrCreateUserDomain("user2", domain.getCode());
    }

    private User getUser(String userName) {
        User user = new User();
        user.setUserName(userName);
        return user;
    }

    private AuthenticationEntity getPluginUser(String userName) {
        AuthenticationEntity authenticationEntity = new AuthenticationEntity();
        authenticationEntity.setUserName(userName);
        return authenticationEntity;
    }

    @Test
    public void removeDomain() throws Exception {
        ReflectionTestUtils.setField(userDomainManagementService, "domainTaskExecutor", new DomibusTaskExecutorTestImpl());
        when(userDomainDao.deleteByDomain(domain.getCode())).thenReturn(2);

        userDomainManagementService.onDomainRemoved(domain);
        verify(domibusLocalCacheService).clearCache(DomibusLocalCacheService.USER_DOMAIN_CACHE);
    }

}
