package eu.domibus.plugin.fs.worker;

import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomainExtService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobExecutionContext;

import java.util.function.BooleanSupplier;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.any;

/**
 * @author FERNANDES Henrique, GONCALVES Bruno
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class FSPurgeReceivedWorkerTest {

    @Mock
    private FSPurgeReceivedService purgeReceivedService;

    @InjectMocks
    private FSPurgeReceivedWorker purgeReceivedWorker;

    @Mock
    private DomainExtService domainExtService;

    @Mock
    private DomainContextExtService domainContextExtService;

    @Test
    public void testExecuteJob(@Mock final JobExecutionContext context) throws Exception {
        purgeReceivedWorker.executeJob(context, null);
        InOrder inOrder = inOrder(purgeReceivedService);
        inOrder.verify(purgeReceivedService).purgeMessages(any(BooleanSupplier.class));
    }

}
