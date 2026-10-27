package eu.domibus.core.monitoring;

import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.monitoring.domain.*;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.scheduler.DomibusScheduler;
import eu.domibus.core.user.UserService;
import eu.domibus.api.property.DomibusConfigurationService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Soumya Chandran (azhikso)
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusMonitoringDefaultEbms3ServiceTest {
    @InjectMocks
    DomibusMonitoringDefaultService domibusMonitoringDefaultService;

    @Mock
    UserService userManagementService;

    @Mock
    JMSManager jmsManager;

    @Mock
    DomibusScheduler domibusQuartzScheduler;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    DomainContextProvider domainContextProvider;

    private static final String DB_STATUS_FILTER = "db";

    private static final String JMS_STATUS_FILTER = "jmsBroker";

    private static final String QUARTZ_STATUS_FILTER = "quartzTrigger";

    private static final String ALL_STATUS_FILTER = "all";

    @Test
    public void getDomibusStatusDBTest() {
        DataBaseInfo dataBaseInfo = new DataBaseInfo();
        dataBaseInfo.setName(DB_STATUS_FILTER);
        dataBaseInfo.setStatus(MonitoringStatus.NORMAL);
        List<String> filter = new ArrayList<>();
        filter.add(DB_STATUS_FILTER);
        MonitoringInfo monitoringInfo = domibusMonitoringDefaultService.getMonitoringDetails(filter);

        Assertions.assertNotNull(monitoringInfo);
        verify(userManagementService).findUsers();
    }

    @Test
    public void getDomibusStatusJMSBrokerTest() {
        JmsBrokerInfo jmsBrokerInfo = new JmsBrokerInfo();
        jmsBrokerInfo.setName(JMS_STATUS_FILTER);
        jmsBrokerInfo.setStatus(MonitoringStatus.NORMAL);
        List<String> filter = new ArrayList<>();
        filter.add(JMS_STATUS_FILTER);
        when(jmsManager.getDestinationSize("pull")).thenReturn(5L);

        MonitoringInfo monitoringInfo = domibusMonitoringDefaultService.getMonitoringDetails(filter);

        Assertions.assertNotNull(monitoringInfo);
    }

    @Test
    public void getDomibusStatusQuartzTriggerTest() throws Exception {
        final String QUARTZ_STATUS_FILTER = "quartzTrigger";
        QuartzInfo quartzInfo = new QuartzInfo();
        List<QuartzTriggerDetails> triggerInfoList = new ArrayList<>();
        QuartzTriggerDetails triggerInfo = new QuartzTriggerDetails();
        triggerInfo.setJobName("Retry Worker");
        triggerInfoList.add(triggerInfo);
        QuartzSchedulerDetails schedulerDetails = new QuartzSchedulerDetails();
        schedulerDetails.setQuartzTriggerDetails(triggerInfoList);
        List<QuartzSchedulerDetails> schedulers = new ArrayList<>();
        schedulers.add(schedulerDetails);
        quartzInfo.setQuartzSchedulerDetails(schedulers);
        List<String> filter = new ArrayList<>();
        filter.add(QUARTZ_STATUS_FILTER);
        when(domibusConfigurationService.isMultiTenantAware()).thenReturn(false);
        when(domibusQuartzScheduler.getQuartzInfo()).thenReturn(quartzInfo);

        MonitoringInfo monitoringInfo = domibusMonitoringDefaultService.getMonitoringDetails(filter);

        Assertions.assertNotNull(monitoringInfo);
    }

    @Test
    public void getDomibusStatusAllTest() throws Exception {
        QuartzInfo quartzInfo = new QuartzInfo();
        List<QuartzTriggerDetails> triggerInfoList = new ArrayList<>();
        QuartzTriggerDetails triggerInfo = new QuartzTriggerDetails();
        triggerInfo.setJobName("Retry Worker");
        triggerInfoList.add(triggerInfo);
        QuartzSchedulerDetails schedulerDetails = new QuartzSchedulerDetails();
        schedulerDetails.setQuartzTriggerDetails(triggerInfoList);
        List<QuartzSchedulerDetails> schedulers = new ArrayList<>();
        schedulers.add(schedulerDetails);
        quartzInfo.setName(QUARTZ_STATUS_FILTER);
        quartzInfo.setQuartzSchedulerDetails(schedulers);
        List<String> filter = new ArrayList<>();
        filter.add(ALL_STATUS_FILTER);
        when(jmsManager.getDestinationSize("pull")).thenReturn(5L);
        when(domibusConfigurationService.isMultiTenantAware()).thenReturn(false);
        when(domibusQuartzScheduler.getQuartzInfo()).thenReturn(quartzInfo);

        MonitoringInfo monitoringInfo = domibusMonitoringDefaultService.getMonitoringDetails(filter);

        Assertions.assertNotNull(monitoringInfo);
        verify(userManagementService).findUsers();
    }

    @Test
    public void getDataBaseDetailsTest() {

        DataBaseInfo dataBaseInfo = domibusMonitoringDefaultService.getDataBaseDetails();

        Assertions.assertNotNull(dataBaseInfo);
        verify(userManagementService).findUsers();
    }

    @Test
    public void getJMSBrokerDetailsTest() {

        when(jmsManager.getDestinationSize("pull")).thenReturn(5L);

        JmsBrokerInfo jmsBrokerInfo = domibusMonitoringDefaultService.getJMSBrokerDetails();

        Assertions.assertNotNull(jmsBrokerInfo);
    }

    @Test
    public void getQuartzDetailsTest() {
        QuartzInfo quartzInfo = new QuartzInfo();
        List<QuartzTriggerDetails> triggerInfoList = new ArrayList<>();
        QuartzTriggerDetails triggerInfo = new QuartzTriggerDetails();
        quartzInfo.setName("Quartz Trigger");
        triggerInfoList.add(triggerInfo);
        QuartzSchedulerDetails schedulerDetails = new QuartzSchedulerDetails();
        schedulerDetails.setQuartzTriggerDetails(triggerInfoList);
        List<QuartzSchedulerDetails> schedulers = new ArrayList<>();
        schedulers.add(schedulerDetails);
        quartzInfo.setQuartzSchedulerDetails(schedulers);
        when(domibusConfigurationService.isMultiTenantAware()).thenReturn(false);
        when(domibusQuartzScheduler.getQuartzInfo()).thenReturn(quartzInfo);

        QuartzInfo quartzInfoResult = domibusMonitoringDefaultService.getQuartzInfo();

        Assertions.assertNotNull(quartzInfoResult);
    }
}
