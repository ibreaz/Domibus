package eu.domibus.property;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_VAULT_CREDENTIALS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_VAULT_PROPERTY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_UI_TITLE_NAME;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.ACTIVE_MQ_JMXURL;
import static eu.domibus.api.property.DomibusPropertyMetadata.NAME_SEPARATOR;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
public class GlobalPropertyMetadataManagerIT extends AbstractTomcatTestIT {

    private static final Domain RED_DOMAIN = new Domain("red", "Red");

    @Autowired
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Autowired
    private DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private DomibusPropertyResourceHelperImpl configurationPropertyResourceHelper;

    @Autowired
    private DomainContextProvider domainContextProvider;

    @Test
    public void hasKnownProperty_nonexistent() {
        String propertyName = "non-existent-property";

        boolean res = globalPropertyMetadataManager.hasKnownProperty(propertyName);
        Assertions.assertFalse(res);
    }

    @Test
    public void hasKnownProperty_existent() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;

        boolean res = globalPropertyMetadataManager.hasKnownProperty(propertyName);
        Assertions.assertTrue(res);
    }

    @Test
    public void getPropertyMetadata_nonexistent_createOnTheFly() {
        String propertyName = "non-existent-property";

        DomibusPropertyMetadata res = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assertions.assertNotNull(res);
        Assertions.assertEquals(propertyName, res.getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Usage.ANY.getValue(), res.getUsage());
    }

    @Test
    public void getPropertyMetadata_existent() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;

        DomibusPropertyMetadata res = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assertions.assertNotNull(res);
        Assertions.assertEquals(propertyName, res.getName());
    }

    @Test
    public void getPropertyMetadata_activeMqJmxUrl_keepsTomcatMetadataType() {
        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(ACTIVE_MQ_JMXURL);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(ACTIVE_MQ_JMXURL, metadata.getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.COMMA_SEPARATED_LIST.name(), metadata.getType());
    }

    @Test
    public void getComposableProperty_createNested() {
        String composablePropertyName = "composable_property";
        String nestedPropertyName = composablePropertyName + ".prop1";
        DomibusPropertyMetadata propertyMetadata = DomibusPropertyMetadata.getGlobalProperty(composablePropertyName);
        propertyMetadata.setComposable(true);
        globalPropertyMetadataManager.getAllProperties().put(composablePropertyName, propertyMetadata);

        DomibusPropertyMetadata res = globalPropertyMetadataManager.getComposableProperty(nestedPropertyName);

        Assertions.assertNotNull(res);
        Assertions.assertEquals(composablePropertyName, res.getName());
        Assertions.assertEquals(true, res.isComposable());
    }

    @Test
    public void hasKnownProperty_composable() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "IT_MPC_NAME";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;

        Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC,
                    suffix,
                    Map.of("[mpcName]", "5"),
                    true);

            Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(propertyName));

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
        } finally {
            domainContextProvider.setCurrentDomain(defaultDomain);
            configurationPropertyResourceHelper.deleteChildProperties(
                    DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC,
                    suffix,
                    true);
        }
    }

    @Test
    public void getPropertyMetadata_pullRequestPerMpc_dynamicDirectLeaf_materialized() {
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + ".MPC_NAME";

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(propertyName, metadata.getName());
        Assertions.assertEquals(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, metadata.getParentName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.NUMERIC.name(), metadata.getType());
        Assertions.assertFalse(metadata.isComposable());
    }

    @Test
    public void getPropertyMetadata_vaultDynamicDirectLeaf_materialized() {
        String propertyName = DOMIBUS_PROPERTY_VAULT_PROPERTY + ".managedKey";
        String credentialPropertyName = DOMIBUS_PROPERTY_VAULT_CREDENTIALS + ".credentialAlias";

        DomibusPropertyMetadata propertyMetadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        DomibusPropertyMetadata credentialMetadata = globalPropertyMetadataManager.getPropertyMetadata(credentialPropertyName);

        Assertions.assertNotNull(propertyMetadata);
        Assertions.assertEquals(propertyName, propertyMetadata.getName());
        Assertions.assertEquals(DOMIBUS_PROPERTY_VAULT_PROPERTY, propertyMetadata.getParentName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), propertyMetadata.getType());
        Assertions.assertFalse(propertyMetadata.isComposable());

        Assertions.assertNotNull(credentialMetadata);
        Assertions.assertEquals(credentialPropertyName, credentialMetadata.getName());
        Assertions.assertEquals(DOMIBUS_PROPERTY_VAULT_CREDENTIALS, credentialMetadata.getParentName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.PASSWORD.name(), credentialMetadata.getType());
        Assertions.assertFalse(credentialMetadata.isComposable());
    }

    @Test
    public void getPropertyMetadata_dispatcherPriorityValue_materializedFromRuntimeProperties() {
        String ruleProperty = DOMIBUS_DISPATCHER_PRIORITY + ".rule1";
        String serviceProperty = ruleProperty + ".service";
        String actionProperty = ruleProperty + ".action";
        String valueProperty = ruleProperty + ".value";
        String concurrencyProperty = ruleProperty + ".concurrency";

        Map<String, String> configuredValues = new LinkedHashMap<>();
        configuredValues.put(ruleProperty, "Priority rule 1");
        configuredValues.put(serviceProperty, "service1");
        configuredValues.put(actionProperty, "action1,action2");
        configuredValues.put(valueProperty, "5");
        configuredValues.put(concurrencyProperty, "2-5");

        configuredValues.forEach(domibusPropertyProvider::setProperty);

        Assertions.assertEquals("Priority rule 1", domibusPropertyProvider.getProperty(ruleProperty));
        Assertions.assertEquals("service1", domibusPropertyProvider.getProperty(serviceProperty));
        Assertions.assertEquals("action1,action2", domibusPropertyProvider.getProperty(actionProperty));
        Assertions.assertEquals("5", domibusPropertyProvider.getProperty(valueProperty));
        Assertions.assertEquals("2-5", domibusPropertyProvider.getProperty(concurrencyProperty));

        DomibusPropertyMetadata valueMetadata = globalPropertyMetadataManager.getPropertyMetadata(valueProperty);
        DomibusPropertyMetadata concurrencyMetadata = globalPropertyMetadataManager.getPropertyMetadata(concurrencyProperty);

        Assertions.assertNotNull(valueMetadata);
        Assertions.assertEquals(valueProperty, valueMetadata.getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.NUMERIC.name(), valueMetadata.getType());
        Assertions.assertEquals(DOMIBUS_DISPATCHER_PRIORITY, valueMetadata.getParentName());
        Assertions.assertEquals("rule1.value", valueMetadata.getChildName());
        Assertions.assertFalse(valueMetadata.isComposable());

        Assertions.assertNotNull(concurrencyMetadata);
        Assertions.assertEquals(concurrencyProperty, concurrencyMetadata.getName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.CONCURRENCY.name(), concurrencyMetadata.getType());
        Assertions.assertEquals(DOMIBUS_DISPATCHER_PRIORITY, concurrencyMetadata.getParentName());
        Assertions.assertEquals("rule1.concurrency", concurrencyMetadata.getChildName());
        Assertions.assertFalse(concurrencyMetadata.isComposable());
    }

    @Test
    public void getPropertyMetadata_securityProfileChild_materializedFromCoreMetadata() {
        String propertyName = DOMIBUS_SECURITY_PROFILE + ".rsa.enabled";

        Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(propertyName));

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(propertyName, metadata.getName());
        Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, metadata.getParentName());
        Assertions.assertEquals("rsa.enabled", metadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), metadata.getType());
        Assertions.assertTrue(metadata.isWritable());
        Assertions.assertFalse(metadata.isComposable());
    }

    @Test
    public void startupMetadataAlreadyContainsSecurityProfileRuntimeChild_beforeFirstLookup() {
        String propertyName = DOMIBUS_SECURITY_PROFILE + ".rsa.enabled";

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getAllProperties().get(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(propertyName, metadata.getName());
        Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, metadata.getParentName());
        Assertions.assertEquals("rsa.enabled", metadata.getChildName());
        Assertions.assertFalse(metadata.isComposable());
    }

    @Test
    public void startupMetadataAlreadyContainsSecurityProfileTypeChildren_beforeFirstLookup() {
        assertMaterializedRuntimeProperty(globalPropertyMetadataManager.getAllProperties(),
                DOMIBUS_SECURITY_PROFILE + ".rsa_bst.key.private.sign.type",
                DOMIBUS_SECURITY_PROFILE,
                DomibusPropertyMetadata.Type.STRING);

        assertMaterializedRuntimeProperty(globalPropertyMetadataManager.getAllProperties(),
                DOMIBUS_SECURITY_PROFILE + ".rsa_bst.key.private.decrypt.type",
                DOMIBUS_SECURITY_PROFILE,
                DomibusPropertyMetadata.Type.STRING);
    }

        @Test
        public void startupMetadataAlreadyContainsRuntimeComposableProperties_forAllPatterns() {
        Map<String, DomibusPropertyMetadata> allProperties = globalPropertyMetadataManager.getAllProperties();

        assertMaterializedRuntimeProperty(allProperties,
            "domibus.entityManagerFactory.jpaProperty.hibernate.format_sql",
            "domibus.entityManagerFactory.jpaProperty",
            DomibusPropertyMetadata.Type.BOOLEAN);

        assertMaterializedRuntimeProperty(allProperties,
            DOMIBUS_SECURITY_PROFILE + ".rsa.enabled",
            DOMIBUS_SECURITY_PROFILE,
            DomibusPropertyMetadata.Type.BOOLEAN);

        assertMaterializedRuntimeProperty(allProperties,
            DOMIBUS_SECURITY_PROFILE + ".rsa_bst.key.private.sign.type",
            DOMIBUS_SECURITY_PROFILE,
            DomibusPropertyMetadata.Type.STRING);

        assertMaterializedRuntimeProperty(allProperties,
            DOMIBUS_SECURITY_PROFILE + ".rsa_bst.key.private.decrypt.type",
            DOMIBUS_SECURITY_PROFILE,
            DomibusPropertyMetadata.Type.STRING);

        assertMaterializedRuntimeProperty(allProperties,
            DOMIBUS_DISPATCHER_PRIORITY + ".rule1",
            DOMIBUS_DISPATCHER_PRIORITY,
            DomibusPropertyMetadata.Type.STRING);

        assertMaterializedRuntimeProperty(allProperties,
            DOMIBUS_DISPATCHER_PRIORITY + ".rule1.value",
            DOMIBUS_DISPATCHER_PRIORITY,
            DomibusPropertyMetadata.Type.NUMERIC);

        assertMaterializedRuntimeProperty(allProperties,
            DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + ".MPC_NAME",
            DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC,
            DomibusPropertyMetadata.Type.NUMERIC);

        assertMaterializedRuntimeProperty(allProperties,
            DOMIBUS_PROPERTY_VAULT_PROPERTY + ".managedKey",
            DOMIBUS_PROPERTY_VAULT_PROPERTY,
            DomibusPropertyMetadata.Type.STRING);

    }

    @Test
    public void securityProfile_runtimeMaterialization_doesNotDuplicateParentPrefixIntoChildSuffix() {
        String duplicatedParentPrefix = NAME_SEPARATOR + DOMIBUS_SECURITY_PROFILE + NAME_SEPARATOR;

        Map<String, DomibusPropertyMetadata> malformedSecurityProfileEntries = globalPropertyMetadataManager.getAllProperties().entrySet().stream()
                .filter(entry -> entry.getKey().startsWith(DOMIBUS_SECURITY_PROFILE + NAME_SEPARATOR))
                .filter(entry -> StringUtils.contains(entry.getKey(), duplicatedParentPrefix))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        Assertions.assertTrue(malformedSecurityProfileEntries.isEmpty(), () -> "Malformed security profile metadata entries found: " + malformedSecurityProfileEntries.keySet());
    }

    private void assertMaterializedRuntimeProperty(Map<String, DomibusPropertyMetadata> allProperties,
                                                   String propertyName,
                                                   String expectedParentName,
                                                   DomibusPropertyMetadata.Type expectedType) {
        DomibusPropertyMetadata metadata = allProperties.get(propertyName);

        Assertions.assertNotNull(metadata, () -> "Missing eager metadata for property " + propertyName);
        Assertions.assertEquals(expectedParentName, metadata.getParentName());
        Assertions.assertEquals(expectedType.name(), metadata.getType());
        Assertions.assertFalse(metadata.isComposable());
    }
}
