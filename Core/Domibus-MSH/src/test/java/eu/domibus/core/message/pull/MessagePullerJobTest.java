package eu.domibus.core.message.pull;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.message.MessageExchangeService;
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
 * @author Soumya Chandran
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MessagePullerJobTest {

    @InjectMocks
    MessagePullerJob messagePullerJob;

    @Mock
    private MessageExchangeService messageExchangeService;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private DomainService domainService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain) throws JobExecutionException {

        messagePullerJob.executeJob(context, domain);
        verify(messageExchangeService).initiatePullRequests(any(BooleanSupplier.class));
    }

    @Test
    public void setQuartzJobSecurityContext() {

        messagePullerJob.setQuartzJobSecurityContext();
        verify(authUtils).setAuthenticationToSecurityContext("retry_user", "retry_password", AuthRole.ROLE_AP_ADMIN);
    }
}
