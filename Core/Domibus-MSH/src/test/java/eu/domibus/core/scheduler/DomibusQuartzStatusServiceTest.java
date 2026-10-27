package eu.domibus.core.scheduler;

import eu.domibus.api.monitoring.domain.MonitoringStatus;
import eu.domibus.api.monitoring.domain.QuartzInfo;
import eu.domibus.api.monitoring.domain.QuartzSchedulerDetails;
import eu.domibus.api.monitoring.domain.QuartzTriggerDetails;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.shutdown.DomibusShutdownService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * JUnit for {@link DomibusQuartzStatusServiceImpl}
 *
 * @author Breaz Ionut
 * @since 5.2
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusQuartzStatusServiceTest {
    @InjectMocks
    private DomibusQuartzStatusServiceImpl domibusQuartzStatusServiceImpl;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomibusShutdownService domibusShutdownService;

    @Test
    public void hasRunningJobs() {
        QuartzInfo quartzInfo = new QuartzInfo();
        QuartzTriggerDetails triggerDetails = new QuartzTriggerDetails();
        triggerDetails.setTriggerStatus(MonitoringStatus.BLOCKED);
        QuartzSchedulerDetails sd = new QuartzSchedulerDetails();
        List<QuartzTriggerDetails> tl = new ArrayList<>();
        tl.add(triggerDetails);
        sd.setQuartzTriggerDetails(tl);
        quartzInfo.setQuartzSchedulerDetails(Collections.singletonList(sd));

        Assertions.assertTrue(domibusQuartzStatusServiceImpl.hasRunningJobs(quartzInfo));

        triggerDetails.setTriggerStatus(MonitoringStatus.NORMAL);

        Assertions.assertFalse(domibusQuartzStatusServiceImpl.hasRunningJobs(quartzInfo));
    }
}
