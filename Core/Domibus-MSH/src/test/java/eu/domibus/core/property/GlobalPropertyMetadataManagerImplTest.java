package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.services.DomibusPropertyManagerExt;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class GlobalPropertyMetadataManagerImplTest {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(GlobalPropertyMetadataManagerImplTest.class);

    @InjectMocks
    GlobalPropertyMetadataManagerImpl globalPropertyMetadataManager;

    @Mock
    DomibusCoreMapper coreMapper;

    @Mock
    NestedPropertiesManager nestedPropertiesManager;

    @Mock
    DomibusPropertyManagerExt propertyManager1;

    @Mock
    DomibusPropertyManagerExt propertyManager2;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected DomibusPropertyMetadataMapper domibusPropertyMetadataMapper;

    List<DomibusPropertyMetadataManagerSPI> propertyMetadataManagers = new ArrayList<>();
    private List<DomibusPropertyManagerExt> extPropertyManagers = new ArrayList<>();

    Map<String, DomibusPropertyMetadata> allPropertyMetadataMap = new HashMap<>();
    Map<String, DomibusPropertyMetadata> internalPropertyMetadataMap = new HashMap<>();
    Map<String, DomibusPropertyMetadataDTO> props1;
    Map<String, DomibusPropertyMetadata> props2;
    String domainCode = "domain1";
    Domain domain = new Domain(domainCode, "DomainName1");

    @BeforeEach
    public void setUp() {
        extPropertyManagers = Arrays.asList(propertyManager1, propertyManager2);
        globalPropertyMetadataManager = new GlobalPropertyMetadataManagerImpl(propertyMetadataManagers, extPropertyManagers, nestedPropertiesManager, domibusPropertyMetadataMapper);
        globalPropertyMetadataManager.loadInternalProperties();
        props1 = Arrays.stream(new DomibusPropertyMetadataDTO[]{
                new DomibusPropertyMetadataDTO(DOMIBUS_UI_TITLE_NAME, DomibusPropertyMetadataDTO.Usage.DOMAIN, true),
                new DomibusPropertyMetadataDTO(DOMIBUS_SEND_MESSAGE_MESSAGE_ID_PATTERN, DomibusPropertyMetadataDTO.Usage.DOMAIN, false),
                new DomibusPropertyMetadataDTO(DOMIBUS_PLUGIN_PASSWORD_POLICY_PATTERN, DomibusPropertyMetadataDTO.Usage.DOMAIN, true),
        }).collect(Collectors.toMap(DomibusPropertyMetadataDTO::getName, x -> x));

        props2 = Arrays.stream(new DomibusPropertyMetadata[]{
                new DomibusPropertyMetadata(DOMIBUS_UI_SUPPORT_TEAM_NAME, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_PASSWORD_POLICY_VALIDATION_MESSAGE, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_EXPIRATION, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DEFAULT_PASSWORD_EXPIRATION, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DONT_REUSE_LAST, DomibusPropertyMetadata.Usage.DOMAIN, true),
        }).collect(Collectors.toMap(DomibusPropertyMetadata::getName, x -> x));
    }

    @Test
    public void getPropertyMetadataNotNullPropertyTest() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        DomibusPropertyMetadata prop = Mockito.mock(DomibusPropertyMetadata.class);
        allPropertyMetadataMap.put(propertyName, prop);
        Mockito.doNothing().when(globalPropertyMetadataManager).loadPropertiesIfNotFound(propertyName);
        Mockito.doReturn(new DomibusPropertyMetadata()).when(globalPropertyMetadataManager).clonePropertyMetadata(Mockito.eq(DOMIBUS_UI_TITLE_NAME), Mockito.any());
        globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Mockito.verify(globalPropertyMetadataManager).loadPropertiesIfNotFound(propertyName);
        Mockito.verify(globalPropertyMetadataManager).clonePropertyMetadata(Mockito.eq(DOMIBUS_UI_TITLE_NAME), Mockito.any());
    }

    @Test
    public void getPropertyMetadataWithComposeablePropertyTest() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        DomibusPropertyMetadata propMeta = Mockito.mock(DomibusPropertyMetadata.class);
        propMeta.setUsage(1);
        Mockito.doNothing().when(globalPropertyMetadataManager).loadPropertiesIfNotFound(propertyName);
        Mockito.doReturn(propMeta).when(globalPropertyMetadataManager).getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
        Mockito.doReturn(propMeta).when(globalPropertyMetadataManager).clonePropertyMetadata(DOMIBUS_UI_TITLE_NAME, propMeta);
        DomibusPropertyMetadata meta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assertions.assertNotNull(meta);
        Mockito.verify(globalPropertyMetadataManager).loadPropertiesIfNotFound(propertyName);
        Mockito.verify(globalPropertyMetadataManager).getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
        Mockito.verify(globalPropertyMetadataManager).clonePropertyMetadata(DOMIBUS_UI_TITLE_NAME, propMeta);
        Mockito.verify(propMeta).setName(propertyName);
    }

    @Test
    public void initializeIfNeededTest_loadExternalProps() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        Mockito.doNothing().when(globalPropertyMetadataManager).loadInternalProperties();
        globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
        Mockito.verify(globalPropertyMetadataManager, Mockito.times(1)).loadExternalProperties();
    }

    @Test
    public void initializeIfNeededTest_loadInternalProps() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        Mockito.doReturn(true).when(globalPropertyMetadataManager).hasProperty(allPropertyMetadataMap, propertyName);
        globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
        Mockito.verify(globalPropertyMetadataManager, Mockito.never()).loadExternalPropertiesIfNeeded();
    }

    @Test
    public void initializeIfNeededNullPropertyMetadataMapTest() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        Mockito.doReturn(false).when(globalPropertyMetadataManager).hasProperty(allPropertyMetadataMap, propertyName);
        globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
        Mockito.verify(globalPropertyMetadataManager, Mockito.times(1)).loadExternalProperties();
    }

    @Test
    public void getManagerForProperty_internal() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        Mockito.doNothing().when(globalPropertyMetadataManager).loadPropertiesIfNotFound(propertyName);
        Mockito.doReturn(true).when(globalPropertyMetadataManager).hasProperty(internalPropertyMetadataMap, propertyName);
        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);
        Assertions.assertNull(manager);
    }

    @Test
    public void getManagerForProperty_external() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        Mockito.doReturn(false).when(globalPropertyMetadataManager).hasProperty(internalPropertyMetadataMap, propertyName);
        Mockito.doReturn(false).when(propertyManager1).hasKnownProperty(propertyName);
        Mockito.doReturn(true).when(propertyManager2).hasKnownProperty(propertyName);
        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);
        Assertions.assertEquals(propertyManager2, manager);
    }

    @Test
    void getManagerForProperty_not_found() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        Mockito.doNothing().when(globalPropertyMetadataManager).loadPropertiesIfNotFound(propertyName);
        Mockito.doReturn(false).when(globalPropertyMetadataManager).hasProperty(internalPropertyMetadataMap, propertyName);
        Mockito.doReturn(false).when(propertyManager1).hasKnownProperty(propertyName);
        Mockito.doReturn(false).when(propertyManager2).hasKnownProperty(propertyName);
        Assertions.assertThrows(DomibusPropertyException.class, () -> globalPropertyMetadataManager.getManagerForProperty(propertyName));
    }

    @Test
    public void loadExternalPropertiesIfNeeded() {
        Mockito.doNothing().when(globalPropertyMetadataManager).loadExternalProperties();
        globalPropertyMetadataManager.loadExternalPropertiesIfNeeded();
        globalPropertyMetadataManager.loadExternalPropertiesIfNeeded();
        Mockito.verify(globalPropertyMetadataManager, Mockito.times(1)).loadExternalProperties();
    }

    @Test
    public void loadExternalPropertiesTest() {
        DomibusPropertyMetadata propMeta = Mockito.mock(DomibusPropertyMetadata.class);
        Mockito.doReturn(props1).when(propertyManager1).getKnownProperties();
        // Mockito.doReturn(propMeta).when(coreMapper).propertyMetadataDTOTopropertyMetadata(Mockito.any());
        globalPropertyMetadataManager.loadExternalProperties(propertyManager1);
        Mockito.verify(propertyManager1).getKnownProperties();
        // Mockito.verify(coreMapper, Mockito.times(props1.size())).propertyMetadataDTOTopropertyMetadata(Mockito.any());
    }

    @Test
    public void loadPropertiesTest() {
        DomibusPropertyMetadataManagerSPI propertyManager = Mockito.mock(DomibusPropertyMetadataManagerSPI.class);
        Mockito.doReturn(props2).when(propertyManager).getKnownProperties();
        globalPropertyMetadataManager.loadProperties(propertyManager, "tomcatManager");
        Mockito.verify(propertyManager).getKnownProperties();
    }

    @Test
    public void testSynchronizedBlocksWhenAddingPropertiesOnTheFly() {
        ExecutorService ex = Executors.newFixedThreadPool(3);
        Map<String, Future<DomibusPropertyMetadata>> futures = new HashMap<>();
        for (int i = 0; i < 100; i++) {
            String newPropertyName = "propertyName" + new Random().nextInt();
            Future<DomibusPropertyMetadata> get = ex.submit(() -> globalPropertyMetadataManager.getPropertyMetadata(newPropertyName));
            futures.put(newPropertyName, get);
        }
        futures.forEach((newPropertyName, future) -> {
            try {
                DomibusPropertyMetadata metadata = future.get();
                Assertions.assertNotNull(metadata);
            } catch (InterruptedException e) {
                LOG.debug("Interrupted", e);
            } catch (ExecutionException e) {
                LOG.error("Unexpected error", e);
                Assertions.fail(e.getClass().getSimpleName() + " caught");
            }
        });
    }

    @Test
    public void hasComposableProperty() {
        String propertyName = "domibus.composable.property.suffix1";
        String compPropertyName = "domibus.composable.property";
        List<String> nestedProps = Arrays.asList("suffix1");
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();
        DomibusPropertyMetadata propMeta = Mockito.mock(DomibusPropertyMetadata.class);
        Mockito.doReturn(propMeta).when(globalPropertyMetadataManager).getComposablePropertyMetadata(map, propertyName);
        Mockito.doReturn(compPropertyName).when(propMeta).getName();
        Mockito.doReturn(nestedProps).when(nestedPropertiesManager).getNestedProperties(propMeta);
        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);
        Assertions.assertTrue(result);
    }

    @Test
    public void hasComposablePropertyNegative() {
        String propertyName = "domibus.composable.property.suffix1";
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();
        Mockito.doReturn(null).when(globalPropertyMetadataManager).getComposablePropertyMetadata(map, propertyName);
        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);
        Assertions.assertFalse(result);
    }

    @Test
    public void hasComposablePropertyNegative2() {
        String propertyName = "domibus.composable.property.suffix1";
        String compPropertyName = "domibus.composable.property";
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();
        List<String> nestedProps = Arrays.asList();
        DomibusPropertyMetadata propMeta = Mockito.mock(DomibusPropertyMetadata.class);
        Mockito.doReturn(propMeta).when(globalPropertyMetadataManager).getComposablePropertyMetadata(map, propertyName);
        Mockito.doReturn(compPropertyName).when(propMeta).getName();
        Mockito.doReturn(nestedProps).when(nestedPropertiesManager).getNestedProperties(propMeta);
        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);
        Assertions.assertFalse(result);
    }
}
