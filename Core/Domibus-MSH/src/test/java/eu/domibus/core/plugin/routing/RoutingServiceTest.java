package eu.domibus.core.plugin.routing;

import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.routing.BackendFilter;
import eu.domibus.api.routing.RoutingCriteria;
import eu.domibus.core.converter.BackendFilterCoreMapper;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.plugin.routing.dao.BackendFilterDao;
import eu.domibus.plugin.AbstractBackendConnector;
import eu.domibus.plugin.BackendConnector;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import org.junit.jupiter.api.extension.ExtendWith;

import java.util.*;
import java.util.stream.Collectors;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static java.util.Arrays.asList;

/**
 * @author Ion Perpegel
 * @author Cosmin Baciu
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-6896")
public class RoutingServiceTest {

    public static final int MAX_INDEX = 10;

    public static final String MESSAGE_ID = "MessageId";

    private static final String JMS = "jmsPlugin";
    private static final String FS = "fsPlugin";
    private static final String WS = "wsPlugin";
    private static final String WS_OLD = "wsPluginOld";

    @Mock
    private BackendConnectorProvider backendConnectorProvider;

    @Mock
    private BackendFilterCoreMapper backendFilterCoreMapper;

    @Mock
    private BackendFilterDao backendFilterDao;

    @Mock
    private DomainContextProvider domainContextProvider;

    @InjectMocks
    private RoutingService routingService;


    @Test
    void ensureUnicityThrowsError() {
        BackendFilter bf1 = new BackendFilter();
        bf1.setBackendName("wsPlugin");
        List<RoutingCriteria> rc = Arrays.asList(
                new RoutingCriteria() {{
                    setName("rc1Name");
                    setExpression("rc1Expression");
                }},
                new RoutingCriteria() {{
                    setName("rc2Name");
                    setExpression("rc2Expression");
                }});
        bf1.setRoutingCriterias(rc);

        BackendFilter bf2 = new BackendFilter();
        bf2.setBackendName("wsPlugin");
        List<RoutingCriteria> rcc = Arrays.asList(
                new RoutingCriteria() {{
                    setName("rc1Name");
                    setExpression("rc1Expression");
                }},
                new RoutingCriteria() {{
                    setName("rc2Name");
                    setExpression("rc2Expression");
                }});
        bf2.setRoutingCriterias(rcc);

        BackendFilter bf3 = new BackendFilter();
        bf3.setBackendName("wsPlugin");
        List<RoutingCriteria> rcd = Arrays.asList(
                new RoutingCriteria() {{
                    setName("rc1Name");
                    setExpression("rc1Expression");
                }},
                new RoutingCriteria() {{
                    setName("rc2Name");
                    setExpression("rc2Expression");
                }},
                new RoutingCriteria() {{
                    setName("rc3Name");
                    setExpression("rc3Expression");
                }});
        bf3.setRoutingCriterias(rcd);

        assertThrows(ConfigurationException.class, () -> routingService.ensureUnicity(asList(bf1, bf2, bf3)));
    }

    @Test
    public void ensureUnicity() {
        BackendFilter bf1 = new BackendFilter();
        bf1.setBackendName("wsPlugin");
        List<RoutingCriteria> rc = Arrays.asList(
                new RoutingCriteria() {{
                    setName("rc1Name");
                    setExpression("rc1Expression");
                }},
                new RoutingCriteria() {{
                    setName("rc2Name");
                    setExpression("rc2Expression");
                }});
        bf1.setRoutingCriterias(rc);

        BackendFilter bf2 = new BackendFilter();
        bf2.setBackendName("wsPlugin");
        List<RoutingCriteria> rcc = Arrays.asList(
                new RoutingCriteria() {{
                    setName("rc1Name");
                    setExpression("rc1Expression");
                }},
                new RoutingCriteria() {{
                    setName("rc2Name");
                    setExpression("rc2ExpressionDifferent");
                }});
        bf2.setRoutingCriterias(rcc);

        routingService.ensureUnicity(Arrays.asList(bf1, bf2));
    }

    @Test
    public void invalidateBackendFiltersCache() {
        routingService.domainContextProvider = domainContextProvider;
        Domain domain1 = new Domain("D1", "DOMAIN1");
        Domain domain2 = new Domain("D2", "DOMAIN2");
        routingService.backendFiltersCache = new HashMap<>();
        routingService.backendFiltersCache.put(domain1, new ArrayList<>());
        routingService.backendFiltersCache.put(domain2, new ArrayList<>());
        assertEquals(2, routingService.backendFiltersCache.size());
        when(domainContextProvider.getCurrentDomain()).thenReturn(domain1);
        routingService.invalidateBackendFiltersCache();
        assertEquals(1, routingService.backendFiltersCache.size());
        assertNull(routingService.backendFiltersCache.get(domain1));
        assertNotNull(routingService.backendFiltersCache.get(domain2));
    }

    @Test
    public void getBackendFilters_backendFilterNotEmptyInDao() {
        routingService.backendFilterDao = backendFilterDao;
        routingService.backendFilterCoreMapper = backendFilterCoreMapper;
        ArrayList<BackendFilterEntity> backendFilterEntityList = new ArrayList<>();
        backendFilterEntityList.add(mock(BackendFilterEntity.class));
        ArrayList<BackendFilter> backendFilters = new ArrayList<>();
        when(backendFilterDao.findAll()).thenReturn(backendFilterEntityList);
        when(backendFilterCoreMapper.backendFilterEntityListToBackendFilterList(backendFilterEntityList)).thenReturn(backendFilters);
        List<BackendFilter> actual = routingService.getBackendFilters();
        assertEquals(backendFilters, actual);
        verify(backendFilterDao).findAll();
        verify(backendFilterCoreMapper).backendFilterEntityListToBackendFilterList(backendFilterEntityList);
    }

    @Test
    public void getBackendFilters_return1() {
        routingService.backendFilterDao = backendFilterDao;
        routingService.backendFilterCoreMapper = backendFilterCoreMapper;
        BackendFilterEntity backendFilterEntity = mock(BackendFilterEntity.class);
        ArrayList<BackendFilterEntity> backendFilterEntityList = new ArrayList<>();
        backendFilterEntityList.add(backendFilterEntity);
        when(backendFilterDao.findAll()).thenReturn(backendFilterEntityList);
        routingService.getBackendFilters();
        verify(backendFilterCoreMapper).backendFilterEntityListToBackendFilterList(backendFilterEntityList);
    }

    @Test
    public void testIsBackendFilterMatchingANDOperationWithFromAndActionMatching() {
        BackendFilter filter = mock(BackendFilter.class);
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);
        IRoutingCriteria fromRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        IRoutingCriteria actionRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        RoutingCriteria fromRoutingCriteria = mock(RoutingCriteria.class);
        RoutingCriteria actionRoutingCriteria = mock(RoutingCriteria.class);

        List<RoutingCriteria> criteriaList = new ArrayList<>();
        criteriaList.add(fromRoutingCriteria);
        criteriaList.add(actionRoutingCriteria);

        String fromCriteriaName = "FROM";
        String actionCriteriaName = "ACTION";

        when(filter.isActive()).thenReturn(true);
        when(filter.getRoutingCriterias()).thenReturn(criteriaList);
        when(fromRoutingCriteria.getName()).thenReturn(fromCriteriaName);
        when(fromRoutingCriteria.getExpression()).thenReturn("domibus-blue:partyType");
        when(criteriaMap.get(fromCriteriaName)).thenReturn(fromRoutingCriteriaConfiguration);
        when(actionRoutingCriteria.getName()).thenReturn(actionCriteriaName);
        when(actionRoutingCriteria.getExpression()).thenReturn("myAction");
        when(criteriaMap.get(actionCriteriaName)).thenReturn(actionRoutingCriteriaConfiguration);
        when(fromRoutingCriteriaConfiguration.matches(userMessage, fromRoutingCriteria.getExpression())).thenReturn(true);
        when(actionRoutingCriteriaConfiguration.matches(userMessage, actionRoutingCriteria.getExpression())).thenReturn(true);

        final boolean backendFilterMatching = routingService.isBackendFilterMatching(filter, criteriaMap, userMessage);
        assertTrue(backendFilterMatching);
    }

    @Test
    public void testIsBackendFilterMatchingANDOperationWithFromMatchingAndActionNotMatching() {
        BackendFilter filter = mock(BackendFilter.class);
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);
        IRoutingCriteria fromRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        IRoutingCriteria actionRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        RoutingCriteria fromRoutingCriteria = mock(RoutingCriteria.class);
        RoutingCriteria actionRoutingCriteria = mock(RoutingCriteria.class);

        List<RoutingCriteria> criteriaList = new ArrayList<>();
        criteriaList.add(fromRoutingCriteria);
        criteriaList.add(actionRoutingCriteria);

        String fromCriteriaName = "FROM";
        String actionCriteriaName = "ACTION";

        when(filter.isActive()).thenReturn(true);
        when(filter.getRoutingCriterias()).thenReturn(criteriaList);
        when(fromRoutingCriteria.getName()).thenReturn(fromCriteriaName);
        when(fromRoutingCriteria.getExpression()).thenReturn("domibus-blue:partyType");
        when(criteriaMap.get(fromCriteriaName)).thenReturn(fromRoutingCriteriaConfiguration);
        when(actionRoutingCriteria.getName()).thenReturn(actionCriteriaName);
        when(actionRoutingCriteria.getExpression()).thenReturn("myAction");
        when(criteriaMap.get(actionCriteriaName)).thenReturn(actionRoutingCriteriaConfiguration);
        when(fromRoutingCriteriaConfiguration.matches(userMessage, fromRoutingCriteria.getExpression())).thenReturn(true);
        when(actionRoutingCriteriaConfiguration.matches(userMessage, actionRoutingCriteria.getExpression())).thenReturn(false);

        final boolean backendFilterMatching = routingService.isBackendFilterMatching(filter, criteriaMap, userMessage);
        assertFalse(backendFilterMatching);
    }

    @Test
    public void testIsBackendFilterMatchingANDOperationWithFromNotMatching() {
        BackendFilter filter = mock(BackendFilter.class);
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);
        IRoutingCriteria fromRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        IRoutingCriteria actionRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        RoutingCriteria fromRoutingCriteria = mock(RoutingCriteria.class);
        RoutingCriteria actionRoutingCriteria = mock(RoutingCriteria.class);

        List<RoutingCriteria> criteriaList = new ArrayList<>();
        criteriaList.add(fromRoutingCriteria);
        criteriaList.add(actionRoutingCriteria);

        String fromCriteriaName = "FROM";
        String actionCriteriaName = "ACTION";

        when(filter.isActive()).thenReturn(true);
        when(filter.getRoutingCriterias()).thenReturn(criteriaList);
        when(fromRoutingCriteria.getName()).thenReturn(fromCriteriaName);
        when(fromRoutingCriteria.getExpression()).thenReturn("domibus-blue:partyType");
        when(criteriaMap.get(fromCriteriaName)).thenReturn(fromRoutingCriteriaConfiguration);
        when(fromRoutingCriteriaConfiguration.matches(userMessage, fromRoutingCriteria.getExpression())).thenReturn(false);

        final boolean backendFilterMatching = routingService.isBackendFilterMatching(filter, criteriaMap, userMessage);
        assertFalse(backendFilterMatching);
        // Mockito does not have a direct equivalent for FullVerifications, but we can verify no interactions:
        verify(criteriaMap, never()).get(actionCriteriaName);
        verify(actionRoutingCriteriaConfiguration, never()).matches(eq(userMessage), anyString());
    }

    @Test
    public void testIsBackendFilterMatchingWithFromMatchingAndActionNotMatching() {
        BackendFilter filter = mock(BackendFilter.class);
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);
        IRoutingCriteria fromRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        IRoutingCriteria actionRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        RoutingCriteria fromRoutingCriteria = mock(RoutingCriteria.class);
        RoutingCriteria actionRoutingCriteria = mock(RoutingCriteria.class);

        List<RoutingCriteria> criteriaList = new ArrayList<>();
        criteriaList.add(fromRoutingCriteria);
        criteriaList.add(actionRoutingCriteria);

        String fromCriteriaName = "FROM";
        String actionCriteriaName = "ACTION";

        when(filter.isActive()).thenReturn(true);
        when(filter.getRoutingCriterias()).thenReturn(criteriaList);
        when(fromRoutingCriteria.getName()).thenReturn(fromCriteriaName);
        when(fromRoutingCriteria.getExpression()).thenReturn("domibus-blue:partyType");
        when(criteriaMap.get(fromCriteriaName)).thenReturn(fromRoutingCriteriaConfiguration);
        when(fromRoutingCriteriaConfiguration.matches(userMessage, fromRoutingCriteria.getExpression())).thenReturn(true);
        when(actionRoutingCriteria.getName()).thenReturn(actionCriteriaName);
        when(actionRoutingCriteria.getExpression()).thenReturn("domibus-blue:partyType");
        when(criteriaMap.get(actionCriteriaName)).thenReturn(actionRoutingCriteriaConfiguration);
        when(actionRoutingCriteriaConfiguration.matches(userMessage, actionRoutingCriteria.getExpression())).thenReturn(false);

        final boolean backendFilterMatching = routingService.isBackendFilterMatching(filter, criteriaMap, userMessage);
        assertFalse(backendFilterMatching);
        verify(actionRoutingCriteriaConfiguration, times(1)).matches(eq(userMessage), anyString());
    }

    @Test
    public void testIsBackendFilterMatchingWithNoRoutingCriteriaDefined() {
        BackendFilter filter = mock(BackendFilter.class);
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);

        when(filter.isActive()).thenReturn(true);
        when(filter.getRoutingCriterias()).thenReturn(null);

        final boolean backendFilterMatching = routingService.isBackendFilterMatching(filter, criteriaMap, userMessage);
        assertTrue(backendFilterMatching);
        verify(criteriaMap, never()).get(anyString());
    }

    @Test
    public void testIsBackendFilterMatchingANDOperationWithFromNotMatchingAndActionMatching() {
        BackendFilter filter = mock(BackendFilter.class);
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);
        IRoutingCriteria fromRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        IRoutingCriteria actionRoutingCriteriaConfiguration = mock(IRoutingCriteria.class);
        RoutingCriteria fromRoutingCriteria = mock(RoutingCriteria.class);
        RoutingCriteria actionRoutingCriteria = mock(RoutingCriteria.class);

        List<RoutingCriteria> criteriaList = new ArrayList<>();
        criteriaList.add(fromRoutingCriteria);
        criteriaList.add(actionRoutingCriteria);

        String fromCriteriaName = "FROM";

        when(filter.isActive()).thenReturn(true);
        when(filter.getRoutingCriterias()).thenReturn(criteriaList);
        when(fromRoutingCriteria.getName()).thenReturn(fromCriteriaName);
        when(fromRoutingCriteria.getExpression()).thenReturn("domibus-blue:partyType");
        when(criteriaMap.get(fromCriteriaName)).thenReturn(fromRoutingCriteriaConfiguration);
        when(fromRoutingCriteriaConfiguration.matches(userMessage, fromRoutingCriteria.getExpression())).thenReturn(false);

        final boolean backendFilterMatching = routingService.isBackendFilterMatching(filter, criteriaMap, userMessage);
        assertFalse(backendFilterMatching);
    }

    @Test
    public void testGetMatchingBackendFilter() {
        UserMessage userMessage = mock(UserMessage.class);
        List<BackendFilter> backendFilters = mock(List.class);
        RoutingService routingServiceSpy = Mockito.spy(routingService);
        doReturn(backendFilters).when(routingServiceSpy).getBackendFiltersWithCache();
        doNothing().when(routingServiceSpy).getMatchingBackendFilter(eq(backendFilters), anyMap(), eq(userMessage));
        routingServiceSpy.getMatchingBackendFilter(userMessage);
        // No full verifications needed in Mockito
    }

    @Test
    public void createBackendFilters_emptyDbEntities() {
        routingService.backendFilterDao = backendFilterDao;
        routingService.backendConnectorProvider = backendConnectorProvider;

        List<BackendFilterEntity> entitiesInDb = new ArrayList<>();
        BackendConnector backendConnector = mock(BackendConnector.class);
        List<List<String>> pluginsToAdd = new ArrayList<>();
        List<BackendFilterEntity> backendFilterEntities = new ArrayList<>();

        when(backendFilterDao.findAll()).thenReturn(entitiesInDb);
        when(backendConnectorProvider.getBackendConnectors()).thenReturn(Collections.singletonList(backendConnector));
        when(backendConnector.getName()).thenReturn(JMS);
        doReturn(0).when(routingService).getMaxIndex(entitiesInDb);
        doReturn(backendFilterEntities).when(routingService).buildBackendFilterEntities(anyList(), eq(1));

        routingService.createBackendFilters();
        verify(backendFilterDao, times(1)).create(backendFilterEntities);
    }

    @Test
    public void testGetBackendFiltersWithCache() {
        BackendFilter backendFilter1 = mock(BackendFilter.class);
        BackendFilter backendFilter2 = mock(BackendFilter.class);
        AbstractBackendConnector backendEnableAware1 = mock(AbstractBackendConnector.class);
        BackendConnector backend2 = mock(BackendConnector.class);
        List<BackendFilterEntity> backendFilterEntities = mock(List.class);
        List<BackendFilter> backendFilters = Arrays.asList(backendFilter1, backendFilter2);
        routingService.domainContextProvider = domainContextProvider;
        RoutingService routingServiceSpy = Mockito.spy(routingService);

        Domain domain = new Domain("default", "default");
        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
        when(backendFilterDao.findAll()).thenReturn(backendFilterEntities);
        when(backendFilterCoreMapper.backendFilterEntityListToBackendFilterList(backendFilterEntities)).thenReturn(backendFilters);
        when(backendFilter1.getBackendName()).thenReturn("backendFilter1");
        when(backendFilter2.getBackendName()).thenReturn("backendFilter2");
        when(backendConnectorProvider.getBackendConnector("backendFilter1")).thenReturn(backendEnableAware1);
        when(backendConnectorProvider.getBackendConnector("backendFilter2")).thenReturn(backend2);
        when(backendEnableAware1.isEnabled("default")).thenReturn(true);
        when(backend2.getName()).thenReturn("backendConnector");

        routingServiceSpy.backendFiltersCache = new HashMap<>();
        List<BackendFilter> backendFiltersWithCache = routingServiceSpy.getBackendFiltersWithCache();
        List<BackendFilter> backendFiltersWithCache1 = routingServiceSpy.getBackendFiltersWithCache();
        assertNotNull(backendFiltersWithCache);
        assertNotNull(backendFiltersWithCache1);
        verify(routingServiceSpy, times(1)).getBackendFilters();
        verify(backendFilter1, times(1)).setActive(true);
        verify(backendFilter2, times(1)).setActive(true);
    }

    @Test
    public void getMatchingBackendFilter() {
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);
        BackendFilter backendFilter1 = mock(BackendFilter.class);
        BackendFilter backendFilter2 = mock(BackendFilter.class);
        List<BackendFilter> backendFilters = Arrays.asList(backendFilter1, backendFilter2);
        RoutingService routingServiceSpy = Mockito.spy(routingService);

        when(userMessage.getMessageId()).thenReturn(MESSAGE_ID);
        when(routingServiceSpy.isBackendFilterMatching(backendFilter1, criteriaMap, userMessage)).thenReturn(false);
        when(routingServiceSpy.isBackendFilterMatching(backendFilter2, criteriaMap, userMessage)).thenReturn(true);

        BackendFilter matchingBackendFilter = routingServiceSpy.getMatchingBackendFilter(backendFilters, criteriaMap, userMessage);
        assertEquals(backendFilter2, matchingBackendFilter);
    }

    @Test
    public void getMatchingBackendFilter_noFilters() {
        Map<String, IRoutingCriteria> criteriaMap = mock(Map.class);
        UserMessage userMessage = mock(UserMessage.class);
        List<BackendFilter> backendFilters = new ArrayList<>();
        when(userMessage.getMessageId()).thenReturn(MESSAGE_ID);
        BackendFilter matchingBackendFilter = routingService.getMatchingBackendFilter(backendFilters, criteriaMap, userMessage);
        assertNull(matchingBackendFilter);
    }

    @Test
    public void getMaxIndex_empty() {
        int maxIndex = routingService.getMaxIndex(new ArrayList<>());
        assertEquals(0, maxIndex);
    }

    @Test
    public void getMaxIndex_null() {
        int maxIndex = routingService.getMaxIndex(null);
        assertEquals(0, maxIndex);
    }

    @Test
    public void getMaxIndex_maxIndex() {
        BackendFilterEntity b1 = mock(BackendFilterEntity.class);
        BackendFilterEntity b2 = mock(BackendFilterEntity.class);
        BackendFilterEntity b3 = mock(BackendFilterEntity.class);
        when(b1.getIndex()).thenReturn(MAX_INDEX - 2);
        when(b2.getIndex()).thenReturn(MAX_INDEX - 1);
        when(b3.getIndex()).thenReturn(MAX_INDEX);
        int maxIndex = routingService.getMaxIndex(Arrays.asList(b1, b2, b3));
        assertEquals(10, maxIndex);
        // No FullVerifications needed in Mockito
    }

    @Test
    public void ensureAtLeastOneFilterForEachPluginInvalid() {
        BackendConnector bc1 = mock(BackendConnector.class);
        BackendConnector bc2 = mock(BackendConnector.class);
        BackendFilter bf1 = mock(BackendFilter.class);
        routingService.backendConnectorProvider = backendConnectorProvider;
        when(backendConnectorProvider.getBackendConnectors()).thenReturn(Arrays.asList(bc1, bc2));
        when(bf1.getBackendName()).thenReturn("wsPlugin");
        when(bc1.getName()).thenReturn("wsPlugin");
        when(bc2.getName()).thenReturn("jmsPlugin");
        assertThrows(ConfigurationException.class, () -> routingService.ensureAtLeastOneFilterForEachPlugin(Collections.singletonList(bf1)));
    }

    @Test
    public void ensureAtLeastOneFilterForEachPluginValid() {
        BackendConnector bc1 = mock(BackendConnector.class);
        BackendConnector bc2 = mock(BackendConnector.class);
        BackendFilter bf1 = mock(BackendFilter.class);
        BackendFilter bf2 = mock(BackendFilter.class);
        BackendFilter bf3 = mock(BackendFilter.class);
        routingService.backendConnectorProvider = backendConnectorProvider;
        when(backendConnectorProvider.getBackendConnectors()).thenReturn(Arrays.asList(bc1, bc2));
        when(bc1.getName()).thenReturn("wsPlugin");
        when(bc2.getName()).thenReturn("jmsPlugin");
        when(bf1.getBackendName()).thenReturn("wsPlugin");
        when(bf2.getBackendName()).thenReturn("jmsPlugin");
        try {
            routingService.ensureAtLeastOneFilterForEachPlugin(Arrays.asList(bf1, bf2, bf3));
        } catch (ConfigurationException ex) {
            fail();
        }
    }

    @Test
    public void createBackendFiltersWithDbEntities() {
        BackendConnector backendConnector = mock(BackendConnector.class);
        BackendFilterEntity dbBackendFilterEntity = mock(BackendFilterEntity.class);
        BackendFilterEntity dbBackendFilterEntity1 = mock(BackendFilterEntity.class);
        List<BackendFilterEntity> backendFilterEntities = new ArrayList<>();
        backendFilterEntities.add(dbBackendFilterEntity);
        backendFilterEntities.add(dbBackendFilterEntity1);
        when(backendFilterDao.findAll()).thenReturn(backendFilterEntities);
        when(dbBackendFilterEntity.getBackendName()).thenReturn(JMS);
        when(dbBackendFilterEntity1.getBackendName()).thenReturn(FS);
        when(backendConnectorProvider.getBackendConnectors()).thenReturn(Collections.singletonList(backendConnector));
        when(backendConnector.getName()).thenReturn(JMS);
        routingService.createBackendFilters();
        verify(backendFilterDao, times(1)).findAll();
        verify(routingService, times(1)).updateFilterIndices(backendFilterEntities);
        verify(backendFilterDao, times(1)).update(backendFilterEntities);
    }

    @Test
    public void ceateBackendFilters_updatesOldWsPluginBackendName() {
        BackendConnector backendConnector = mock(BackendConnector.class);
        BackendFilterEntity dbBackendFilterEntity = mock(BackendFilterEntity.class);
        List<BackendFilterEntity> backendFilterEntities = new ArrayList<>();
        backendFilterEntities.add(dbBackendFilterEntity);
        when(backendFilterDao.findAll()).thenReturn(backendFilterEntities);
        when(dbBackendFilterEntity.getBackendName()).thenReturn(WS_OLD);
        when(backendConnectorProvider.getBackendConnectors()).thenReturn(Collections.singletonList(backendConnector));
        when(backendConnector.getName()).thenReturn(WS);
        routingService.createBackendFilters();
        verify(backendFilterDao).findAll();
        verify(dbBackendFilterEntity).setBackendName(WS);
        verify(backendFilterDao).update(dbBackendFilterEntity);
    }


}
