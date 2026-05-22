package eu.domibus.core.user.plugin.job;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.user.UserService;
import eu.domibus.core.user.plugin.PluginUserServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.util.function.BooleanSupplier;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.verify;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ActivateSuspendedPluginUsersJobTest {

    @InjectMocks
    ActivateSuspendedPluginUsersJob activateSuspendedPluginUsersJob;

    @Mock
    private PluginUserServiceImpl pluginUserService;

    @Mock
    private UserService userManagementService;

    @Mock
    private DomainService domainService;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    protected AuthUtils authUtils;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain) throws JobExecutionException {

        activateSuspendedPluginUsersJob.executeJob(context, domain);
        verify(pluginUserService).reactivateSuspendedUsers(any(BooleanSupplier.class));
    }

    @Test
    public void setQuartzJobSecurityContext() {

        activateSuspendedPluginUsersJob.setQuartzJobSecurityContext();
        verify(authUtils).setAuthenticationToSecurityContext("domibus-quartz", "domibus-quartz", AuthRole.ROLE_AP_ADMIN);
    }
}
