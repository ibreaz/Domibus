package eu.domibus.plugin.ws.backend.reliability.retry;

import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomainExtService;
import eu.domibus.plugin.ws.backend.dispatch.WSPluginMessageSender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import java.util.function.BooleanSupplier;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.verify;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginBackendSendRetryWorkerTest {

    @Mock
    protected WSPluginBackendScheduleRetryService retryService;

    @Mock
    protected WSPluginMessageSender wsPluginMessageSender;

    @Mock
    protected DomainExtService domainExtService;

    @Mock
    protected DomainContextExtService domainContextExtService;

    @InjectMocks
    protected WSPluginBackendSendRetryWorker retryWorker;

    @Test
    public void executeJob(@Mock JobExecutionContext context) {

        retryWorker.executeJob(context, null);
        verify(retryService).scheduleWaitingForRetry(any(BooleanSupplier.class));
    }
}
