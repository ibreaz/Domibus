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
import mockit.*;
import mockit.integration.junit5.JMockitExtension;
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

@ExtendWith(JMockitExtension.class)
public class GlobalPropertyMetadataManagerImplTest {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(GlobalPropertyMetadataManagerImplTest.class);

    GlobalPropertyMetadataManagerImpl globalPropertyMetadataManager;

    List<DomibusPropertyMetadataManagerSPI> propertyMetadataManagers = new ArrayList<>();

    @Injectable
    DomibusCoreMapper coreMapper;

    private List<DomibusPropertyManagerExt> extPropertyManagers = new ArrayList<>();

    @Injectable
    private NestedPropertiesManager nestedPropertiesManager;

    @Injectable
    private DomibusPropertyManagerExt propertyManager1;

    @Injectable
    private DomibusPropertyManagerExt propertyManager2;

    @Injectable
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    protected DomibusPropertyMetadataMapper domibusPropertyMetadataMapper;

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
        }).collect(Collectors.toMap(x -> x.getName(), x -> x));

        props2 = Arrays.stream(new DomibusPropertyMetadata[]{
                new DomibusPropertyMetadata(DOMIBUS_UI_SUPPORT_TEAM_NAME, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_PASSWORD_POLICY_VALIDATION_MESSAGE, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_EXPIRATION, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DEFAULT_PASSWORD_EXPIRATION, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DONT_REUSE_LAST, DomibusPropertyMetadata.Usage.DOMAIN, true),
        }).collect(Collectors.toMap(x -> x.getName(), x -> x));

    }

    @Test
    public void getPropertyMetadataNotNullPropertyTest(@Injectable DomibusPropertyMetadata prop) {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        allPropertyMetadataMap.put(propertyName, prop);
        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);

            globalPropertyMetadataManager.clonePropertyMetadata(DOMIBUS_UI_TITLE_NAME, (DomibusPropertyMetadata) any);
            result = new DomibusPropertyMetadata();
        }};
        globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        new FullVerifications() {};
    }

    @Test
    public void getPropertyMetadataWithComposeablePropertyTest() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        DomibusPropertyMetadata propMeta = new DomibusPropertyMetadata();
        propMeta.setUsage(1);
        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
            times = 1;
            globalPropertyMetadataManager.getComposablePropertyMetadata(allPropertyMetadataMap, propertyName);
            result = propMeta;
            globalPropertyMetadataManager.clonePropertyMetadata(DOMIBUS_UI_TITLE_NAME, propMeta);
            result = propMeta;
        }};
        DomibusPropertyMetadata meta = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assertions.assertNotNull(meta);
        new Verifications() {{
            allPropertyMetadataMap.get(anyString);
            times = 1;
            propMeta.setName(propertyName);
            times = 1;
        }};
    }

    @Test
    public void getPropertyMetadataWithComposableChildMetadataTest() {
        String propertyName = DOMIBUS_SECURITY_PROFILE + ".rsa.key.private.sign.password";
        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILE, eu.domibus.api.property.Module.MSH, true, DomibusPropertyMetadata.Usage.DOMAIN, true, false, false, true);
        DomibusPropertyMetadata childMetadata = new DomibusPropertyMetadata("key.private.sign.password", DomibusPropertyMetadata.Type.PASSWORD, parentMetadata);
        childMetadata.setEncrypted(true);

        globalPropertyMetadataManager.allPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.allPropertyMetadataMap.put(childMetadata.getQualifiedName(), childMetadata);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(childMetadata.getQualifiedName(), childMetadata);

        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
            times = 1;
        }};

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(propertyName, metadata.getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.PASSWORD.name(), metadata.getType());
        Assertions.assertFalse(metadata.isComposable());
        Assertions.assertTrue(metadata.isEncrypted());
        Assertions.assertNotNull(metadata.getParent());
        Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, metadata.getParent().getName());
    }

    @Test
    public void getPropertyMetadataWithComposableJpaChildMetadataTest() {
        String propertyName = DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_DIALECT;
        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY,
                DomibusPropertyMetadata.Type.CLASS, eu.domibus.api.property.Module.MSH, false, DomibusPropertyMetadata.Usage.GLOBAL, false, false, false, true);
        DomibusPropertyMetadata childMetadata = new DomibusPropertyMetadata("hibernate.dialect", DomibusPropertyMetadata.Type.CLASS, parentMetadata);

        globalPropertyMetadataManager.allPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.allPropertyMetadataMap.put(childMetadata.getQualifiedName(), childMetadata);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(childMetadata.getQualifiedName(), childMetadata);

        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
            times = 1;
        }};

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(propertyName, metadata.getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.CLASS.name(), metadata.getType());
        Assertions.assertFalse(metadata.isComposable());
        Assertions.assertNotNull(metadata.getParent());
        Assertions.assertEquals(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY, metadata.getParent().getName());
        Assertions.assertFalse(metadata.isWritable());
    }

    @Test
    public void initializeIfNeededTest_loadExternalProps() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;

        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadInternalProperties();
            times = 0;
        }};

        globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);

        new Verifications() {{
            globalPropertyMetadataManager.loadExternalProperties();
            times = 1;
        }};
    }

    @Test
    public void initializeIfNeededTest_loadInternalProps() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;

        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.hasProperty(allPropertyMetadataMap, propertyName);
            result = true;
        }};

        globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);

        new Verifications() {{
            globalPropertyMetadataManager.loadExternalPropertiesIfNeeded();
            times = 0;
        }};
    }

    @Test
    public void initializeIfNeededNullPropertyMetadataMapTest() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;
        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.hasProperty(allPropertyMetadataMap, propertyName);
            result = false;
        }};
        globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
        new Verifications() {{
            globalPropertyMetadataManager.loadExternalProperties();
            times = 1;
        }};
    }

    @Test
    public void getManagerForProperty_internal() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;

        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);

            globalPropertyMetadataManager.hasProperty(internalPropertyMetadataMap, propertyName);
            result = true;
        }};

        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);

        Assertions.assertNull(manager);
    }

    @Test
    public void getManagerForProperty_external() {
        String propertyName = "wsplugin.test.property";
        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.hasProperty(internalPropertyMetadataMap, propertyName);
            result = false;
            propertyManager1.hasKnownProperty(propertyName);
            result = false;
            propertyManager2.hasKnownProperty(propertyName);
            result = true;
        }};

        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);

        Assertions.assertEquals(propertyManager2, manager);
    }

    @Test
    void getManagerForProperty_not_found() {
        String propertyName = "wsplugin.unknown.property";
        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);

            globalPropertyMetadataManager.hasProperty(internalPropertyMetadataMap, propertyName);
            result = false;
            propertyManager1.hasKnownProperty(propertyName);
            result = false;
            propertyManager2.hasKnownProperty(propertyName);
            result = false;
        }};

        Assertions.assertThrows(DomibusPropertyException.class, () -> globalPropertyMetadataManager.getManagerForProperty(propertyName));
    }

    @Test
    public void loadExternalPropertiesIfNeeded() {
        globalPropertyMetadataManager.loadExternalPropertiesIfNeeded();
        globalPropertyMetadataManager.loadExternalPropertiesIfNeeded();
        new Verifications() {{
            globalPropertyMetadataManager.loadExternalProperties();
            times = 1;
        }};
    }

    @Test
    public void loadExternalPropertiesTest(@Injectable DomibusPropertyMetadata propMeta) {
        new Expectations(globalPropertyMetadataManager) {{
            propertyManager1.getKnownProperties();
            result = props1;
//            coreMapper.propertyMetadataDTOTopropertyMetadata((DomibusPropertyMetadataDTO) any);
//            result = propMeta;
        }};

        globalPropertyMetadataManager.loadExternalProperties(propertyManager1);

        new Verifications() {{
//            coreMapper.propertyMetadataDTOTopropertyMetadata((DomibusPropertyMetadataDTO) any);
//            times = props1.size();
            allPropertyMetadataMap.put(anyString, propMeta);
            times = props1.size();
        }};
    }

    @Test
    public void loadPropertiesTest(@Mocked DomibusPropertyMetadataManagerSPI propertyManager) {
        new Expectations(globalPropertyMetadataManager) {{
            propertyManager.getKnownProperties();
            result = props2;
        }};

        globalPropertyMetadataManager.loadProperties(propertyManager, "tomcatManager");

        new Verifications() {{
            allPropertyMetadataMap.put(anyString, (DomibusPropertyMetadata) any);
            times = props2.size();
            internalPropertyMetadataMap.put(anyString, (DomibusPropertyMetadata) any);
            times = props2.size();
        }};
    }

    @Test
    public void testSynchronizedBlocksWhenAddingPropertiesOnTheFly() {
        new Expectations(globalPropertyMetadataManager) {{
//            coreMapper.clonePropertyMetadata((DomibusPropertyMetadata)any);
//            result = DomibusPropertyMetadata.getReadOnlyGlobalProperty("dummy");
        }};

        // When multiple properties are added to the properties map at the same time,
        // concurrent access to the map may result in ConcurrentModificationException.
        // This test verifies that this situation does not occur (anymore).

        ExecutorService ex = Executors.newFixedThreadPool(3);

        Map<String, Future<DomibusPropertyMetadata>> futures = new HashMap();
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
    public void hasComposableProperty(@Injectable DomibusPropertyMetadata propMeta) {
        String propertyName = "domibus.composable.property.suffix1";
        String compPropertyName = "domibus.composable.property";

        List<String> nestedProps = Arrays.asList("suffix1");
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();
        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.getComposablePropertyMetadata(map, propertyName);
            result = propMeta;
            propMeta.getName();
            result = compPropertyName;
            nestedPropertiesManager.getNestedProperties(propMeta);
            result = nestedProps;
        }};

        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);
        Assertions.assertTrue(result);
    }

    @Test
    public void hasComposablePropertyNegative(@Injectable DomibusPropertyMetadata propMeta) {
        String propertyName = "domibus.composable.property.suffix1";
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();
        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.getComposablePropertyMetadata(map, propertyName);
            result = null;
        }};

        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);
        Assertions.assertEquals(false, result);
    }

    @Test
    public void hasComposablePropertyNegative2(@Injectable DomibusPropertyMetadata propMeta) {
        String propertyName = "domibus.composable.property.suffix1";
        String compPropertyName = "domibus.composable.property";
        Map<String, DomibusPropertyMetadata> map = new HashMap<>();
        List<String> nestedProps = Arrays.asList();

        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.getComposablePropertyMetadata(map, propertyName);
            result = propMeta;
            propMeta.getName();
            result = compPropertyName;
            nestedPropertiesManager.getNestedProperties(propMeta);
            result = nestedProps;
        }};

        boolean result = globalPropertyMetadataManager.hasComposableProperty(map, propertyName);
        Assertions.assertFalse(result);
    }

    @Test
    void materializeComposableRuntimeMetadataFor_dynamicParentWithDeclaredChildPrototype_materializes() {
        String propertyName = DOMIBUS_DISPATCHER_PRIORITY + ".rule1.service";
        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_PRIORITY,
                eu.domibus.api.property.Module.MSH, true, DomibusPropertyMetadata.Usage.DOMAIN, false, false, false, true);
        parentMetadata.setComposableChildrenPattern(DomibusPropertyMetadata.ComposableChildrenPattern.DYNAMIC);
        DomibusPropertyMetadata childPrototype = new DomibusPropertyMetadata("service", DomibusPropertyMetadata.Type.STRING, parentMetadata);

        globalPropertyMetadataManager.allPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.allPropertyMetadataMap.put(childPrototype.getQualifiedName(), childPrototype);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(childPrototype.getQualifiedName(), childPrototype);

        globalPropertyMetadataManager.materializeComposableRuntimeMetadataFor(propertyName);

        DomibusPropertyMetadata materialized = globalPropertyMetadataManager.allPropertyMetadataMap.get(propertyName);
        Assertions.assertNotNull(materialized);
        Assertions.assertEquals(propertyName, materialized.getName());
        Assertions.assertEquals(parentMetadata.getName(), materialized.getParent().getName());
    }

    @Test
    void materializeComposableRuntimeMetadataFor_staticParent_doesNotMaterialize() {
        String propertyName = DOMIBUS_SECURITY_PROFILE + ".rsa.enabled";
        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILE,
                eu.domibus.api.property.Module.MSH, true, DomibusPropertyMetadata.Usage.DOMAIN, true, false, false, true);
        parentMetadata.setComposableChildrenPattern(DomibusPropertyMetadata.ComposableChildrenPattern.STATIC);
        DomibusPropertyMetadata childPrototype = new DomibusPropertyMetadata("enabled", DomibusPropertyMetadata.Type.BOOLEAN, parentMetadata);

        globalPropertyMetadataManager.allPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.allPropertyMetadataMap.put(childPrototype.getQualifiedName(), childPrototype);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(childPrototype.getQualifiedName(), childPrototype);

        globalPropertyMetadataManager.materializeComposableRuntimeMetadataFor(propertyName);

        Assertions.assertFalse(globalPropertyMetadataManager.allPropertyMetadataMap.containsKey(propertyName));
    }

    @Test
    void materializeComposableRuntimeMetadataFor_dynamicParentWithoutDeclaredChildPrototype_doesNotMaterialize() {
        String propertyName = DOMIBUS_DISPATCHER_PRIORITY + ".rule1.service";
        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata(DOMIBUS_DISPATCHER_PRIORITY,
                eu.domibus.api.property.Module.MSH, true, DomibusPropertyMetadata.Usage.DOMAIN, false, false, false, true);
        parentMetadata.setComposableChildrenPattern(DomibusPropertyMetadata.ComposableChildrenPattern.DYNAMIC);

        globalPropertyMetadataManager.allPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.internalPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);

        globalPropertyMetadataManager.materializeComposableRuntimeMetadataFor(propertyName);

        Assertions.assertFalse(globalPropertyMetadataManager.allPropertyMetadataMap.containsKey(propertyName));
    }

    @Test
    void loadExternalProperties_normalizesPluginComposableChildMetadata() {
        String parentProperty = "wsplugin.push.rules";
        String childProperty = "wsplugin.push.rules.[ruleName].endpoint";
        DomibusPropertyMetadataDTO parentMetadata = new DomibusPropertyMetadataDTO(parentProperty,
                eu.domibus.ext.domain.Module.WS_PLUGIN, false, DomibusPropertyMetadataDTO.Usage.DOMAIN, true, false, false, true);
        parentMetadata.setComposableChildrenPattern(DomibusPropertyMetadataDTO.ComposableChildrenPattern.DYNAMIC);
        DomibusPropertyMetadataDTO childMetadata = new DomibusPropertyMetadataDTO(childProperty,
                DomibusPropertyMetadataDTO.Type.URI, eu.domibus.ext.domain.Module.WS_PLUGIN,
                DomibusPropertyMetadataDTO.Usage.DOMAIN, true);
        DomibusPropertyMetadata mappedParentMetadata = new DomibusPropertyMetadata(parentProperty,
            eu.domibus.api.property.Module.WS_PLUGIN, false, DomibusPropertyMetadata.Usage.DOMAIN, true, false, false, true);
        mappedParentMetadata.setComposableChildrenPattern(DomibusPropertyMetadata.ComposableChildrenPattern.DYNAMIC);
        DomibusPropertyMetadata mappedChildMetadata = new DomibusPropertyMetadata(childProperty,
            DomibusPropertyMetadata.Type.URI, eu.domibus.api.property.Module.WS_PLUGIN, true,
            DomibusPropertyMetadata.Usage.DOMAIN, true, true, false, false);

        Map<String, DomibusPropertyMetadataDTO> externalProperties = new LinkedHashMap<>();
        externalProperties.put(parentProperty, parentMetadata);
        externalProperties.put(childProperty, childMetadata);

        new Expectations(globalPropertyMetadataManager) {{
            propertyManager1.getKnownProperties();
            result = externalProperties;
            domibusPropertyMetadataMapper.propertyMetadataDTOTopropertyMetadata(parentMetadata);
            result = mappedParentMetadata;
            domibusPropertyMetadataMapper.propertyMetadataDTOTopropertyMetadata(childMetadata);
            result = mappedChildMetadata;
        }};

        globalPropertyMetadataManager.loadExternalProperties(propertyManager1);

        DomibusPropertyMetadata normalizedChildMetadata = globalPropertyMetadataManager.allPropertyMetadataMap.get(childProperty);
        Assertions.assertNotNull(normalizedChildMetadata);
        Assertions.assertNotNull(normalizedChildMetadata.getParent());
        Assertions.assertEquals(parentProperty, normalizedChildMetadata.getParentName());
        Assertions.assertEquals("endpoint", normalizedChildMetadata.getName());
    }

    @Test
    void materializeComposableRuntimeMetadataFor_pluginDynamicParent_materializes() {
        String parentProperty = "wsplugin.push.rules";
        String childPrototypeProperty = "wsplugin.push.rules.[ruleName].endpoint";
        String concreteProperty = "wsplugin.push.rules.rule1.endpoint";

        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata(parentProperty,
                eu.domibus.api.property.Module.WS_PLUGIN, false, DomibusPropertyMetadata.Usage.DOMAIN, true, false, false, true);
        parentMetadata.setComposableChildrenPattern(DomibusPropertyMetadata.ComposableChildrenPattern.DYNAMIC);
        DomibusPropertyMetadata childMetadata = new DomibusPropertyMetadata("endpoint", DomibusPropertyMetadata.Type.URI, parentMetadata);

        globalPropertyMetadataManager.allPropertyMetadataMap.put(parentProperty, parentMetadata);
        globalPropertyMetadataManager.allPropertyMetadataMap.put(childPrototypeProperty, childMetadata);

        globalPropertyMetadataManager.materializeComposableRuntimeMetadataFor(concreteProperty);

        DomibusPropertyMetadata materializedMetadata = globalPropertyMetadataManager.allPropertyMetadataMap.get(concreteProperty);
        Assertions.assertNotNull(materializedMetadata);
        Assertions.assertEquals(concreteProperty, materializedMetadata.getName());
        Assertions.assertEquals(parentProperty, materializedMetadata.getParentName());
        Assertions.assertFalse(globalPropertyMetadataManager.internalPropertyMetadataMap.containsKey(concreteProperty));
    }

    @Test
    void getManagerForProperty_pluginDynamicChild_resolvesOwningManager() {
        String propertyName = "wsplugin.push.rules.rule1.endpoint";
        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata("wsplugin.push.rules",
                eu.domibus.api.property.Module.WS_PLUGIN, false, DomibusPropertyMetadata.Usage.DOMAIN, true, false, false, true);
        parentMetadata.setComposableChildrenPattern(DomibusPropertyMetadata.ComposableChildrenPattern.DYNAMIC);
        DomibusPropertyMetadata childPrototype = new DomibusPropertyMetadata("endpoint", DomibusPropertyMetadata.Type.URI, parentMetadata);

        globalPropertyMetadataManager.allPropertyMetadataMap.put(parentMetadata.getQualifiedName(), parentMetadata);
        globalPropertyMetadataManager.allPropertyMetadataMap.put("wsplugin.push.rules.[ruleName].endpoint", childPrototype);

        DomibusPropertyMetadataDTO childPrototypeMetadata = new DomibusPropertyMetadataDTO("wsplugin.push.rules.[ruleName].endpoint",
                DomibusPropertyMetadataDTO.Type.URI, eu.domibus.ext.domain.Module.WS_PLUGIN,
                DomibusPropertyMetadataDTO.Usage.DOMAIN, true);

        new Expectations(globalPropertyMetadataManager) {{
            globalPropertyMetadataManager.loadPropertiesIfNotFound(propertyName);
            propertyManager1.hasKnownProperty(propertyName);
            result = false;
            propertyManager1.getKnownProperties();
            result = Collections.singletonMap(childPrototypeMetadata.getName(), childPrototypeMetadata);
        }};

        DomibusPropertyManagerExt manager = globalPropertyMetadataManager.getManagerForProperty(propertyName);

        Assertions.assertEquals(propertyManager1, manager);
    }
}
