package eu.domibus.core.diagnostics;

import eu.domibus.api.jms.JMSDestination;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.alerts.model.common.AlertCriteria;
import eu.domibus.core.message.MessagesLogInternalService;
import eu.domibus.core.property.DomibusVersionService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.*;

import static org.mockito.Mockito.*;

/**
 * @author Breaz Ionut
 * @since 5.1.9
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DiagnosticsServiceImplTest {

    @InjectMocks
    DiagnosticsServiceImpl diagnosticsService;

    @Mock
    private DomibusVersionService domibusVersionService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private JMSManager jmsManager;

    @Mock
    private eu.domibus.core.alerts.service.AlertService alertService;

    @Mock
    private MessagesLogInternalService messagesLogService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Test
    public void logDiagnosticInfo_withVersionInfo() {
        // Setup
        List<String> diagnosticsList = Arrays.asList("versionInfo");
        Domain domain = new Domain("default", "Default Domain");
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DomibusPropertyMetadataManagerSPI.DOMIBUS_DIAGNOSTICS_LIST)).thenReturn(diagnosticsList);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain);
        when(domibusVersionService.getArtifactName()).thenReturn("Domibus");
        when(domibusVersionService.getArtifactVersion()).thenReturn("5.1.9");
        when(domibusVersionService.getBuiltTime()).thenReturn("2023-01-01");
        when(domibusVersionService.getVersionNumber()).thenReturn("5.1.9");

        // Execute
        diagnosticsService.logDiagnosticInfo();
        verify(domibusVersionService).getArtifactName();

        verify(domibusVersionService).getArtifactVersion();

        verify(domibusVersionService).getBuiltTime();

        verify(domibusVersionService).getVersionNumber();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void logDiagnosticInfo_withoutVersionInfo() {
        // Setup
        List<String> diagnosticsList = Collections.emptyList();
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DomibusPropertyMetadataManagerSPI.DOMIBUS_DIAGNOSTICS_LIST)).thenReturn(diagnosticsList);

        // Execute
        diagnosticsService.logDiagnosticInfo();
        verify(domibusVersionService, never()).getArtifactName();

        verify(domibusVersionService, never()).getArtifactVersion();

        verify(domibusVersionService, never()).getBuiltTime();

        verify(domibusVersionService, never()).getVersionNumber();
    }

    @Test
    public void logDiagnosticInfo_withJmsQueuesInfo() {
        // Setup
        List<String> diagnosticsList = Arrays.asList("jmsQueuesInfo");
        SortedMap<String, JMSDestination> destinations = new TreeMap<>();
        Domain domain = new Domain("default", "Default Domain");

        JMSDestination destination1 = new JMSDestination();
        destination1.setName("queue1");
        destination1.setNumberOfMessages(5L);
        destinations.put("queue1", destination1);

        JMSDestination destination2 = new JMSDestination();
        destination2.setName("queue2");
        destination2.setNumberOfMessages(10L);
        destinations.put("queue2", destination2);
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DomibusPropertyMetadataManagerSPI.DOMIBUS_DIAGNOSTICS_LIST)).thenReturn(diagnosticsList);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain);
        when(jmsManager.getDestinations()).thenReturn(destinations);

        // Execute
        diagnosticsService.logDiagnosticInfo();
        verify(jmsManager).getDestinations();
    }

    @Test
    public void logDiagnosticInfo_withAlertsCounts() {
        // Setup
        List<String> diagnosticsList = Arrays.asList("alertsCounts");
        Domain domain = new Domain("default", "Default Domain");
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DomibusPropertyMetadataManagerSPI.DOMIBUS_DIAGNOSTICS_LIST)).thenReturn(diagnosticsList);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain);
        when(alertService.countAlerts(any(AlertCriteria.class))).thenReturn(10L);

        // Execute
        diagnosticsService.logDiagnosticInfo();
        // Verify countAlerts is called for total count and for each status and type
        verify(alertService, atLeast(1)).countAlerts(any(AlertCriteria.class));
    }

    @Test
    public void logDiagnosticInfo_withMessagesByStatusCounts() {
        // Setup
        List<String> diagnosticsList = Arrays.asList("messagesByStatusCounts");
        Domain domain = new Domain("default", "Default Domain");
        when(domibusPropertyProvider.getCommaSeparatedPropertyValues(DomibusPropertyMetadataManagerSPI.DOMIBUS_DIAGNOSTICS_LIST)).thenReturn(diagnosticsList);
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain);
        when(messagesLogService.countMessages(eq(eu.domibus.api.model.MessageType.USER_MESSAGE), anyMap())).thenReturn(5L);

        // Execute
        diagnosticsService.logDiagnosticInfo();
        // Verify countMessages is called for each message status and for signal messages
        verify(messagesLogService, atLeast(1)).countMessages(eq(eu.domibus.api.model.MessageType.USER_MESSAGE), anyMap());
    }
}
