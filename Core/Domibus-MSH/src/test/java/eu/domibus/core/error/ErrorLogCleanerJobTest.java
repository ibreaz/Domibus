package eu.domibus.core.error;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DatabaseUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import static org.mockito.Mockito.verify;

/**
 * @since 5.0
 * @author Catalin Enache
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ErrorLogCleanerJobTest {

    @InjectMocks
    ErrorLogCleanerJob errorLogCleanerJob;

    @Mock
    private ErrorLogService errorLogService;

    @Mock
    private DomainService domainService;

    @Mock
    private DatabaseUtil databaseUtil;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private DomibusQuartzStatusService domibusQuartzStatusService;

    @Test
    public void executeJob(@Mock JobExecutionContext context, @Mock Domain domain) throws Exception {

        errorLogCleanerJob.executeJob(context, domain);
        verify(errorLogService).deleteErrorLogWithoutMessageIds();
    }
}
