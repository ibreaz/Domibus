package eu.domibus.core.user.multitenancy;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.functions.AuthenticatedProcedure;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.user.UserService;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ActivateSuspendedSuperUsersJobTest {

    @InjectMocks
    ActivateSuspendedSuperUsersJob activateSuspendedSuperUsersJob;


    @Mock
    private UserService userManagementService;

    @Mock
    private DomainService domainService;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Mock
    protected AuthUtils authUtils;

    @Test
    @Disabled("EDELIVERY-16821")
    public void executeJob(@Mock JobExecutionContext context) {

        activateSuspendedSuperUsersJob.executeJob(context);
        AuthenticatedProcedure function;
        AuthRole authRole;
        boolean forceSecurityContext;

        verify(authUtils).runWithDomibusSecurityContext(function = any(), authRole = any(), forceSecurityContext = any());
        assertEquals(AuthRole.ROLE_AP_ADMIN, authRole);
        assertTrue(forceSecurityContext);
        assertNotNull(function);
    }

}
