package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.provider.PModeProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import java.util.function.BooleanSupplier;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SplitAndJoinExpirationWorkerTest {

    @InjectMocks
    SplitAndJoinExpirationWorker splitAndJoinExpirationWorker;

    @Mock
    protected SplitAndJoinService splitAndJoinService;

    @Mock
    private ConfigurationDAO configurationDAO;

    @Mock
    private AuthUtils authUtils;

    @Mock
    protected DomainService domainService;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain) {

        when(configurationDAO.configurationExists()).thenReturn(true);

        when(pModeProvider.hasLegWithSplittingConfiguration()).thenReturn(true);

        splitAndJoinExpirationWorker.executeJob(context, domain);
        verify(splitAndJoinService).handleExpiredGroups(any(BooleanSupplier.class));
    }

    @Test
    public void setQuartzJobSecurityContext() {

        splitAndJoinExpirationWorker.setQuartzJobSecurityContext();
        verify(authUtils).setAuthenticationToSecurityContext("splitAndJoinExpiration_user", "splitAndJoinExpiration_password");
    }
}
