package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.ext.services.DomibusPropertyManagerExt;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

@ExtendWith(MockitoExtension.class)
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

    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver = new ComposablePropertyMetadataResolver();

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
        globalPropertyMetadataManager = new GlobalPropertyMetadataManagerImpl(propertyMetadataManagers, extPropertyManagers,
            nestedPropertiesManager, domibusPropertyMetadataMapper, composablePropertyMetadataResolver,
            new ComposablePropertyHelper(nestedPropertiesManager, composablePropertyMetadataResolver));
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
        GlobalPropertyMetadataManagerImpl spyManager = Mockito.spy(globalPropertyMetadataManager);
        Mockito.doNothing().when(spyManager).loadPropertiesIfNotFound(propertyName);
        Mockito.doReturn(new DomibusPropertyMetadata()).when(spyManager).clonePropertyMetadata(Mockito.eq(DOMIBUS_UI_TITLE_NAME), Mockito.any());

        Assertions.assertNotNull(spyManager.getPropertyMetadata(propertyName));

        Mockito.verify(spyManager).loadPropertiesIfNotFound(propertyName);
        Mockito.verify(spyManager).clonePropertyMetadata(Mockito.eq(DOMIBUS_UI_TITLE_NAME), Mockito.any());
    }

    @Test
    public void getPropertyMetadataWithComposeablePropertyTest() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        DomibusPropertyMetadata propMeta = Mockito.mock(DomibusPropertyMetadata.class);
        GlobalPropertyMetadataManagerImpl spyManager = Mockito.spy(globalPropertyMetadataManager);
        Mockito.doNothing().when(spyManager).loadPropertiesIfNotFound(propertyName);
        // the property resolves to a composable child of an existing composable parent
        Mockito.doReturn(propMeta).when(spyManager).resolveComposableChildMetadata(propertyName);

        DomibusPropertyMetadata meta = spyManager.getPropertyMetadata(propertyName);

        Assertions.assertSame(propMeta, meta);
        Mockito.verify(spyManager).loadPropertiesIfNotFound(propertyName);
        Mockito.verify(spyManager).resolveComposableChildMetadata(propertyName);
        Mockito.verify(spyManager, Mockito.never()).clonePropertyMetadata(Mockito.eq(propertyName), Mockito.any());
    }

    @Test
    public void initializeIfNeededTest_loadExternalProps() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        GlobalPropertyMetadataManagerImpl spyManager = Mockito.spy(globalPropertyMetadataManager);
        Mockito.doNothing().when(spyManager).loadInternalProperties();

        spyManager.loadPropertiesIfNotFound(propertyName);

        Mockito.verify(spyManager, Mockito.times(1)).loadExternalProperties();
    }

    @Test
    public void initializeIfNeededTest_loadInternalProps() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        GlobalPropertyMetadataManagerImpl spyManager = Mockito.spy(globalPropertyMetadataManager);
        // the property is already known from the internal metadata, so no external loading must happen
        Mockito.doNothing().when(spyManager).loadInternalProperties();
        spyManager.allPropertyMetadataMap.put(propertyName, new DomibusPropertyMetadata());

        spyManager.loadPropertiesIfNotFound(propertyName);

        Mockito.verify(spyManager, Mockito.never()).loadExternalProperties();
    }

    @Test
    public void initializeIfNeededNullPropertyMetadataMapTest() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        GlobalPropertyMetadataManagerImpl spyManager = Mockito.spy(globalPropertyMetadataManager);

        spyManager.loadPropertiesIfNotFound(propertyName);

        Mockito.verify(spyManager, Mockito.times(1)).loadExternalProperties();
    }

    @Test
    public void getManagerForProperty_internal() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        GlobalPropertyMetadataManagerImpl spyManager = Mockito.spy(globalPropertyMetadataManager);
        Mockito.doNothing().when(spyManager).loadPropertiesIfNotFound(propertyName);
        spyManager.internalPropertyMetadataMap.put(propertyName, new DomibusPropertyMetadata());

        DomibusPropertyManagerExt manager = spyManager.getManagerForProperty(propertyName);

        Assertions.assertNull(manager);
    }

    @Test
    public void loadExternalPropertiesOnce() {
        GlobalPropertyMetadataManagerImpl spyManager = Mockito.spy(globalPropertyMetadataManager);
        Mockito.doNothing().when(spyManager).loadExternalProperties();

        spyManager.initializeFullMetadataIfNeeded();
        spyManager.initializeFullMetadataIfNeeded();

        Mockito.verify(spyManager, Mockito.times(1)).loadExternalProperties();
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

    /**
     * Listing all property metadata keeps working when a composable child property, such as the number of pull
     * requests of an MPC, is resolved for the first time while the listing is in progress.
     */
    @Test
    public void listingAllPropertiesSurvivesFirstResolutionOfComposableChild() {
        GlobalPropertyMetadataManagerImpl manager = new GlobalPropertyMetadataManagerImpl(
                Collections.singletonList(new CorePropertyMetadataManagerImpl()), new ArrayList<>(),
                nestedPropertiesManager, domibusPropertyMetadataMapper, composablePropertyMetadataResolver,
                new ComposablePropertyHelper(nestedPropertiesManager, composablePropertyMetadataResolver));
        // No threads are started: the two sides of the production race are replayed one after the other in this thread.
        // Listing side (in production the admin property listing): start iterating the shared metadata map.
        Iterator<DomibusPropertyMetadata> listing = manager.getAllProperties().values().iterator();

        // Pull job side (in production another thread): read the per-MPC property for the first time, which adds its
        // resolved metadata to the same shared map.
        manager.getPropertyMetadata(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + ".newMpc");

        // Listing side again: continue over the changed map; a HashMap throws ConcurrentModificationException here.
        Assertions.assertDoesNotThrow(() -> listing.forEachRemaining(Assertions::assertNotNull));
    }

    @Test
    public void hasComposableProperty() {
        String propertyName = "domibus.composable.property.suffix1";
        String compPropertyName = "domibus.composable.property";
        List<String> nestedProps = Arrays.asList("suffix1");
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();
        DomibusPropertyMetadata propMeta = Mockito.mock(DomibusPropertyMetadata.class);
        Mockito.doReturn(true).when(propMeta).isComposable();
        Mockito.doReturn(compPropertyName).when(propMeta).getName();
        map.put(compPropertyName, propMeta);
        Mockito.doReturn(nestedProps).when(nestedPropertiesManager).getNestedProperties(propMeta);

        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);

        Assertions.assertTrue(result);
    }

    @Test
    public void hasComposablePropertyNegative() {
        String propertyName = "domibus.composable.property.suffix1";
        // no composable parent metadata declared for the property
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();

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
        Mockito.doReturn(true).when(propMeta).isComposable();
        Mockito.doReturn(compPropertyName).when(propMeta).getName();
        map.put(compPropertyName, propMeta);
        Mockito.doReturn(nestedProps).when(nestedPropertiesManager).getNestedProperties(propMeta);

        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);

        Assertions.assertFalse(result);
    }

//            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
//            propertyManager1.hasKnownProperty(propertyName);
//            result = false;
//            propertyManager1.getKnownProperties();
//            result = Collections.singletonMap(childPrototypeMetadata.getName(), childPrototypeMetadata);
//        }};
//
//        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);
//
//        Assertions.assertEquals(propertyManager1, manager);
//    }
}
