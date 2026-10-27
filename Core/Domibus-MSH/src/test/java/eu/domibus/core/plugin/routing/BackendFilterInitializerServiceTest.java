package eu.domibus.core.plugin.routing;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.functions.AuthenticatedProcedure;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.plugin.BackendConnector;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
public class BackendFilterInitializerServiceTest {

    @InjectMocks
    BackendFilterInitializerService backendFilterInitializerService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected BackendConnectorProvider backendConnectorProvider;

    @Mock
    protected AuthUtils authUtils;

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Mock
    protected DomainService domainService;

    @Mock
    protected RoutingService routingService;

    @Mock
    BackendConnector<?, ?> backendConnector;

    @Mock
    Domain domain;

    @Captor
    ArgumentCaptor<AuthenticatedProcedure> procedureCaptor;

    @Captor
    ArgumentCaptor<AuthRole> roleCaptor;

    @Captor
    ArgumentCaptor<Boolean> forceSetContextCaptor;

    @BeforeEach
    public void setup() {
        // Mockito will inject mocks automatically
    }

    @Test
    public void updateMessageFiltersSingleTenancy() {
        List<BackendConnector<?, ?>> backendConnectors = new ArrayList<>();
        backendConnectors.add(backendConnector);

        when(backendConnectorProvider.getBackendConnectors()).thenReturn(backendConnectors);
        when(domibusPropertyProvider.isSingleTenantAware()).thenReturn(true);

        doNothing().when(authUtils).runWithDomibusSecurityContext(any(AuthenticatedProcedure.class), any(AuthRole.class), anyBoolean());

        backendFilterInitializerService.updateMessageFilters();

        verify(authUtils).runWithDomibusSecurityContext(procedureCaptor.capture(), roleCaptor.capture(), forceSetContextCaptor.capture());
        Assertions.assertNotNull(procedureCaptor.getValue());
        Assertions.assertEquals(AuthRole.ROLE_ADMIN, roleCaptor.getValue());
        Assertions.assertTrue(forceSetContextCaptor.getValue()); // always true for audit reasons
    }

    @Test
    @Disabled("EDELIVERY-6896")
    public void updateMessageFiltersMultiTenancy() {
        List<BackendConnector<?, ?>> backendConnectors = new ArrayList<>();
        backendConnectors.add(backendConnector);

        List<Domain> domains = new ArrayList<>();
        domains.add(domain);

        when(backendConnectorProvider.getBackendConnectors()).thenReturn(backendConnectors);
        when(domibusPropertyProvider.isSingleTenantAware()).thenReturn(false);
        when(domainService.getDomains()).thenReturn(Collections.singletonList(domain));

        doNothing().when(routingService).createBackendFilters();
        doNothing().when(backendFilterInitializerService).createBackendFilters(domain);

        backendFilterInitializerService.updateMessageFilters();
        // No assertions, just ensure no exceptions
    }

    @Test
    @Disabled("EDELIVERY-6896")
    public void testInit_noNotificationListenerBeanMap(@Mock BackendConnectorProvider backendConnectorProvider,
                                                      @Mock CriteriaFactory routingCriteriaFactory,
                                                      @Mock BackendFilterEntity backendFilterEntity) {
        when(backendConnectorProvider.getBackendConnectors()).thenReturn(Collections.emptyList());
        Assertions.assertThrows(ConfigurationException.class, () -> backendFilterInitializerService.updateMessageFilters());
    }
}
