package eu.domibus.web.rest;

import com.google.common.collect.Lists;
import eu.domibus.api.alerts.AlertLevel;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DateUtil;
import eu.domibus.core.alerts.model.common.AlertCriteria;
import eu.domibus.core.alerts.model.common.AlertStatus;
import eu.domibus.core.alerts.model.common.AlertType;
import eu.domibus.core.alerts.model.common.EventType;
import eu.domibus.core.alerts.model.service.Alert;
import eu.domibus.core.alerts.model.service.Event;
import eu.domibus.core.alerts.model.web.AlertRo;
import eu.domibus.core.alerts.service.AlertService;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.web.rest.ro.AlertFilterRequestRO;
import eu.domibus.web.rest.ro.AlertResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.bind.ValidationException;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_EXT_AUTH_PROVIDER_ENABLED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@SuppressWarnings({"unchecked", "ResultOfMethodCallIgnored"})
public class AlertResourceTest {
    @InjectMocks
    AlertResource alertResource;

    @Mock
    private AlertService alertService;

    @Mock
    DateUtil dateUtil;

    @Mock
    CsvServiceImpl csvServiceImpl;

    @Mock
    AuthUtils authUtils;

    @Mock
    DomibusTaskExecutor domainTaskExecutor;

    @Mock
    DomibusConfigurationService domibusConfigurationService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    AlertCriteria alertCriteria;
    List<Alert> alerts;

    @Test
    public void findAlertsTest() throws ValidationException {
        initAlertsData();
        when(authUtils.isSuperAdmin()).thenReturn(false);
        when(alertService.countAlerts(any(AlertCriteria.class))).thenReturn(2L);
        when(alertService.findAlerts(any(AlertCriteria.class))).thenReturn(alerts);
        String[] params = {"USER"};
        AlertFilterRequestRO req = new AlertFilterRequestRO() {
            {
                setOrderBy("col1");
                setProcessed("false");
                setParameters(params);
                setDomainAlerts(true);
            }
        };
        AlertResult result = alertResource.findAlerts(req);

        Assertions.assertEquals(2, result.getCount());
        Assertions.assertEquals(1, result.getAlertsEntries().size());
        Assertions.assertEquals("PASSWORD_EXPIRED", result.getAlertsEntries().get(0).getAlertType());
    }

    @Test
    public void retrieveAlertsTest() {
        initAlertsData();
        when(alertService.countAlerts(alertCriteria)).thenReturn(2L);
        when(alertService.findAlerts(alertCriteria)).thenReturn(alerts);

        AlertResult result = alertResource.retrieveAlerts(alertCriteria, true);

        Assertions.assertEquals(2, result.getCount());
        Assertions.assertEquals(1, result.getAlertsEntries().size());
        Assertions.assertEquals(true, result.getAlertsEntries().get(0).isSuperAdmin());
    }

    private void initAlertsData() {
        alertCriteria = new AlertCriteria();
        Alert a = new Alert();
        a.setAlertLevel(AlertLevel.HIGH);
        a.setAlertStatus(AlertStatus.FAILED);
        a.setAlertType(AlertType.PASSWORD_EXPIRED);
        Set<Event> events = new HashSet<>();
        events.add(new Event());
        a.setEvents(events);
        alerts = Arrays.asList(a);
    }

    @Test
    public void getAlertParametersTest() {
        List<String> result = alertResource.getAlertParameters("PASSWORD_EXPIREDxxx");
        Assertions.assertEquals(0, result.size());

        result = alertResource.getAlertParameters("PASSWORD_EXPIRED");
        Assertions.assertEquals(3, result.size());
        Assertions.assertEquals("USER", result.get(0));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void processAlerts_domainAlerts(@Mock AlertRo alertRo, @Mock Alert alert) {
        // GIVEN
        List<AlertRo> alertRos = Lists.newArrayList(alertRo);
        ;
        when(alertResource.filterDomainAlerts(alertRos)).thenReturn(Lists.newArrayList(alert));

        // WHEN
        alertResource.processAlerts(alertRos);
        List<Alert> domainAlerts;
        verify(alertService).updateAlertProcessed(domainAlerts = any());
        assertEquals(Lists.newArrayList(alert),
                domainAlerts, "Should have updated the domain alerts with the correct alert");
        verify(alertResource).filterSuperAlerts(alertRos);
        verify(alertResource).filterDeletedDomainAlerts(alertRos);
        verify(alertResource).filterDeletedSuperAlerts(alertRos);
        verify(domainTaskExecutor).submit(any(Runnable.class));
        verify(alertService).deleteAlerts(anyList());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void processAlerts_superAlerts(@Mock AlertRo alertRo, @Mock Alert alert) {
        // GIVEN
        List<AlertRo> alertRos = Lists.newArrayList(alertRo);
        when(authUtils.isSuperAdmin()).thenReturn(true);
        when(alertResource.filterSuperAlerts(alertRos)).thenReturn(Lists.newArrayList(alert));

        // WHEN
        alertResource.processAlerts(alertRos);

        // Capture the runnable and execute it
        final List<Runnable> runnables = new ArrayList<>();
//        verify(domainTaskExecutor).submit(withCapture(runnables));
//        runnables.get(0).run();
//        List<List<Alert>> invocations = new ArrayList<>();
//        assertEquals(Lists.newArrayList(alert),
//                invocations.get(1), "Should have scheduled the update of super alerts with the correct alert");
//        verify(alertService, times(2)).updateAlertProcessed(withCapture(invocations));
        verify(alertResource).filterDomainAlerts(alertRos);
        verify(alertResource).filterDeletedDomainAlerts(alertRos);
        verify(alertResource).filterDeletedSuperAlerts(alertRos);
        verify(alertService).deleteAlerts(anyList());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void processAlerts_deletedDomainAlerts(@Mock AlertRo alertRo, @Mock Alert alert) {
        // GIVEN
        List<AlertRo> alertRos = Lists.newArrayList(alertRo);
        when(alertResource.filterDeletedDomainAlerts(alertRos)).thenReturn(Lists.newArrayList(alert));

        // WHEN
        alertResource.processAlerts(alertRos);
        List<Alert> deletedAlerts;
        verify(alertService).deleteAlerts(deletedAlerts = any());
        assertEquals(Lists.newArrayList(alert), deletedAlerts, "Should have deleted the correct alerts");
        verify(alertResource).filterDomainAlerts(alertRos);
        verify(alertResource).filterSuperAlerts(alertRos);
        verify(alertResource).filterDeletedSuperAlerts(alertRos);
        verify(domainTaskExecutor).submit(any(Runnable.class));
        verify(alertService).updateAlertProcessed(anyList());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void processAlerts_deletedSuperAlerts(@Mock AlertRo alertRo, @Mock Alert alert) {
        // GIVEN
        List<AlertRo> alertRos = Lists.newArrayList(alertRo);
        when(authUtils.isSuperAdmin()).thenReturn(true);
        when(alertResource.filterDeletedSuperAlerts(alertRos)).thenReturn(Lists.newArrayList(alert));

        // WHEN
        alertResource.processAlerts(alertRos);

        // Capture the runnable and execute it
        final List<Runnable> runnables = new ArrayList<>();
//        verify(domainTaskExecutor).submit(withCapture(runnables));
//        runnables.get(1).run();
//        List<List<Alert>> invocations = new ArrayList<>();
//        assertEquals(Lists.newArrayList(alert),
//                invocations.get(1), "Should have deleted the correct super alerts");
//        verify(alertService, times(2)).deleteAlerts(withCapture(invocations));
        verify(alertResource).filterDomainAlerts(alertRos);
        verify(alertResource).filterSuperAlerts(alertRos);
        verify(alertResource).filterDeletedDomainAlerts(alertRos);
        verify(alertService).updateAlertProcessed(anyList());
    }

//    @Test
//    @Ignore
//    public void filterDomainAlerts(@Injectable AlertRo domainAlert, @Injectable AlertRo superAlert,
//                                   @Injectable AlertRo deletedDomainAlert, @Injectable AlertRo deletedSuperAlert,
//                                   @Injectable Alert filteredAlert) {
//        // GIVEN
//        new Expectations(alertResource) {{
//            domainAlert.isSuperAdmin();
//            result = false;
//            domainAlert.isSuperAdmin();
//            result = true;
//            domainAlert.isDeleted();
//            result = false;
//            deletedDomainAlert.isSuperAdmin();
//            result = false;
//            deletedDomainAlert.isDeleted();
//            result = true;
//            deletedSuperAlert.isSuperAdmin();
//            result = true;
//
//            alertResource.toAlert(domainAlert);
//            result = filteredAlert;
//        }};
//
//        // WHEN
//        List<Alert> result = alertResource.filterDomainAlerts(Lists.newArrayList(domainAlert, superAlert, deletedDomainAlert, deletedSuperAlert));
//
//        // THEN
//        new Verifications() {{
//            assertEquals(Lists.newArrayList(filteredAlert), result, "Should have filtered out the correct domain alerts");
//        }};
//    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void filterSuperAlerts(@Mock AlertRo domainAlert, @Mock AlertRo superAlert,
            @Mock AlertRo deletedDomainAlert, @Mock AlertRo deletedSuperAlert,
            @Mock Alert filteredAlert) {

        when(domainAlert.isSuperAdmin()).thenReturn(false);

        when(superAlert.isSuperAdmin()).thenReturn(true);

        when(superAlert.isDeleted()).thenReturn(false);

        when(deletedDomainAlert.isSuperAdmin()).thenReturn(false);

        when(deletedSuperAlert.isSuperAdmin()).thenReturn(true);

        when(deletedSuperAlert.isDeleted()).thenReturn(true);

        when(alertResource.toAlert(superAlert)).thenReturn(filteredAlert);

        // WHEN
        List<Alert> result = alertResource.filterSuperAlerts(Lists.newArrayList(domainAlert, superAlert, deletedDomainAlert, deletedSuperAlert));
        assertEquals(Lists.newArrayList(filteredAlert), result, "Should have filtered out the correct super alerts");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void filterDeletedDomainAlerts(@Mock AlertRo domainAlert, @Mock AlertRo superAlert,
            @Mock AlertRo deletedDomainAlert, @Mock AlertRo deletedSuperAlert,
            @Mock Alert filteredAlert) {

        when(domainAlert.isDeleted()).thenReturn(false);

        when(superAlert.isDeleted()).thenReturn(false);

        when(deletedDomainAlert.isDeleted()).thenReturn(true);

        when(deletedDomainAlert.isSuperAdmin()).thenReturn(false);

        when(deletedSuperAlert.isDeleted()).thenReturn(true);

        when(deletedSuperAlert.isSuperAdmin()).thenReturn(true);

        when(alertResource.toAlert(deletedDomainAlert)).thenReturn(filteredAlert);

        // WHEN
        List<Alert> result = alertResource.filterDeletedDomainAlerts(Lists.newArrayList(domainAlert, superAlert, deletedDomainAlert, deletedSuperAlert));
        assertEquals(Lists.newArrayList(filteredAlert), result, "Should have filtered out the correct deleted domain alerts");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void filterDeletedSuperAlerts(@Mock AlertRo domainAlert, @Mock AlertRo superAlert,
            @Mock AlertRo deletedDomainAlert, @Mock AlertRo deletedSuperAlert,
            @Mock Alert filteredAlert) {

        when(domainAlert.isDeleted()).thenReturn(false);

        when(superAlert.isDeleted()).thenReturn(false);

        when(deletedDomainAlert.isDeleted()).thenReturn(true);

        when(deletedDomainAlert.isSuperAdmin()).thenReturn(false);

        when(deletedSuperAlert.isDeleted()).thenReturn(true);

        when(deletedSuperAlert.isSuperAdmin()).thenReturn(true);

        when(alertResource.toAlert(deletedSuperAlert)).thenReturn(filteredAlert);

        // WHEN
        List<Alert> result = alertResource.filterDeletedSuperAlerts(Lists.newArrayList(domainAlert, superAlert, deletedDomainAlert, deletedSuperAlert));
        assertEquals(Lists.newArrayList(filteredAlert), result, "Should have filtered out the correct deleted super alerts");
    }


    @Test
    public void toAlert(@Mock AlertRo alertRo) {

        when(alertRo.isProcessed()).thenReturn(true);

        when(alertRo.getEntityId()).thenReturn("13");

        // WHEN
        Alert result = alertResource.toAlert(alertRo);
        assertEquals(13, result.getEntityId(), "Should have set the correct entity ID when converting");
        assertTrue(result.isProcessed(), "Should have set the correct processed flag when converting");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testFetchAndTransformAlerts() {
        initAlertsData(); // 1 alert

        boolean isSuperAdmin = true;
        when(alertService.findAlerts(any(AlertCriteria.class))).thenReturn(alerts);

        List<AlertRo> alertsRO = alertResource.fetchAndTransformAlerts(alertCriteria, isSuperAdmin);
        assertEquals(1, alertsRO.size());
        assertEquals(isSuperAdmin, alertsRO.get(0).isSuperAdmin());
        verify(csvServiceImpl).validateMaxRows(eq(1), any(LongSupplier.class));
        verify(alertService, never()).countAlerts(any(AlertCriteria.class));
    }

    @Test
    public void test_getAlertTypesAsStrings() {

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_EXT_AUTH_PROVIDER_ENABLED)).thenReturn(false);

        List<String> alertTypesAsStrings = alertResource.getAlertTypesAsStrings();
        assertEquals(21, alertTypesAsStrings.size());
        assertTrue(alertTypesAsStrings.containsAll(AlertResource.forbiddenAlertTypesExtAuthProvider.stream().map(alertType -> alertType.name()).collect(Collectors.toSet())));
    }

    @Test
    public void test_getAlertTypesAsStrings_ExtAuthProvider() {

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_EXT_AUTH_PROVIDER_ENABLED)).thenReturn(true);

        List<String> alertTypesAsStrings = alertResource.getAlertTypesAsStrings();
        assertEquals(16, alertTypesAsStrings.size());
        assertFalse(alertTypesAsStrings.containsAll(AlertResource.forbiddenAlertTypesExtAuthProvider.stream().map(alertType -> alertType.name()).collect(Collectors.toSet())));
    }

    @Test
    public void getExcludedColumns() {
        List<String> excludedCert = alertResource.getExcludedColumns(true);
        assertEquals(excludedCert.size(), 5);
        Set<String> set1 = new HashSet<>(Arrays.asList("alertDescription", "deleted", "superAdmin"));
        boolean containsAll = excludedCert.stream().map(Object::toString)
                .anyMatch(s -> set1.remove(s) && set1.isEmpty());
        assertTrue(containsAll, "Checking excluded columns in ST mode:");

        excludedCert = alertResource.getExcludedColumns(false);
        assertEquals(excludedCert.size(), 4);
        Set<String> set2 = new HashSet<>(Collections.singletonList("superAdmin"));
        containsAll = excludedCert.stream().map(Object::toString)
                .anyMatch(s -> set2.remove(s) && set2.isEmpty());
        assertFalse(containsAll, "Checking excluded columns in MT mode:");
    }

    @Test
    public void getAlertParametersForPluginTest(@Mock AlertType alertType, @Mock EventType sourceEvent) {
        List<String> list = alertResource.getAlertParameters("PLUGIN");
        Assertions.assertEquals(0, list.size());
    }
}
