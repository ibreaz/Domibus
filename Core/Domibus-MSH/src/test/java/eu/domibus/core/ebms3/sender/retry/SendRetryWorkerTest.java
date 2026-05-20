package eu.domibus.core.ebms3.sender.retry;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.pmode.ConfigurationDAO;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import java.util.Arrays;
import java.util.List;

import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SendRetryWorkerTest {

    public static final long MESSAGE_ID_1 = 123;
    public static final long MESSAGE_ID_2 = 456;
    public static final long MESSAGE_ID_3 = 789;

    private static List<Long> QUEUED_MESSAGEIDS = Arrays.asList(MESSAGE_ID_1, MESSAGE_ID_2, MESSAGE_ID_3);

    @InjectMocks
    SendRetryWorker sendRetryWorker;

    @Mock
    RetryService retryService;

    @Mock
    AuthUtils authUtils;

    @Mock
    DomainService domainService;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    DatabaseUtil databaseUtil;

    @Mock
    ConfigurationDAO configurationDAO;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    @Disabled("EDELIVERY-16641")
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain) throws Exception {

        when(retryService.getMessagesNotAlreadyScheduled()).thenReturn(QUEUED_MESSAGEIDS);

        when(configurationDAO.configurationExists()).thenReturn(true);

        when(domibusQuartzStatusService.isSchedulerRunning(context)).thenReturn(true);

        sendRetryWorker.executeJob(context, domain);
        verify(retryService).enqueueMessage(MESSAGE_ID_1);
        verify(retryService).enqueueMessage(MESSAGE_ID_2);
        verify(retryService).enqueueMessage(MESSAGE_ID_3);

        verify(retryService).enqueueMessage(anyLong());
    }

    @Test
    public void setQuartzJobSecurityContext() {

        sendRetryWorker.setQuartzJobSecurityContext();
        verify(authUtils).setAuthenticationToSecurityContext("retry_user", "retry_password");
    }
}
