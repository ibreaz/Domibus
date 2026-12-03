package eu.domibus.core.property;

import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.property.DomibusPropertyMetadata;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;

import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_JMS_RECOVERY_RETRY_MAX_AGE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_RETRY_THREADS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_VAULT_CREDENTIALS;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_VAULT_PROPERTY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROXY_PASSWORD;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_UI_TITLE_NAME;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CorePropertyMetadataManagerImplTest {

    @InjectMocks
    CorePropertyMetadataManagerImpl corePropertyMetadataManager;

    @Mock
    ApplicationContext applicationContext;

    @Test
    public void getKnownProperties_nonExisting() {
        Map<String, DomibusPropertyMetadata> props = corePropertyMetadataManager.getKnownProperties();
        DomibusPropertyMetadata actual = props.get("non_existing");

        Assertions.assertEquals(null, actual);
    }

    @Test
    public void getKnownProperties() {
        Map<String, DomibusPropertyMetadata> props = corePropertyMetadataManager.getKnownProperties();
        DomibusPropertyMetadata actual = props.get(DOMIBUS_UI_TITLE_NAME);

        Assertions.assertEquals(DOMIBUS_UI_TITLE_NAME, actual.getName());
        Assertions.assertEquals(actual.getUsage(), DomibusPropertyMetadata.Usage.DOMAIN.getValue());
        Assertions.assertTrue(actual.isWithFallback());
    }

    @Test
    public void hasKnownProperty_nonExisting() {
        boolean actual = corePropertyMetadataManager.hasKnownProperty("non_existing");

        Assertions.assertEquals(false, actual);
    }

    @Test
    public void hasKnownProperty() {
        boolean actual = corePropertyMetadataManager.hasKnownProperty(DOMIBUS_UI_TITLE_NAME);

        Assertions.assertTrue(actual);
    }

    @Test
    public void getKnownProperties_getGlobalProperty() {
        Map<String, DomibusPropertyMetadata> props = corePropertyMetadataManager.getKnownProperties();
        DomibusPropertyMetadata actual = props.get(DOMIBUS_PROXY_PASSWORD);

        Assertions.assertEquals(DOMIBUS_PROXY_PASSWORD, actual.getName());
        Assertions.assertEquals("PASSWORD", actual.getType());
        Assertions.assertTrue(actual.isEncrypted());
    }

    @Test
    public void recoveryEnabledIsAWritableBooleanDomainPropertyWithFallback() {
        DomibusPropertyMetadata actual = corePropertyMetadataManager.getKnownProperties().get(DOMIBUS_JMS_RECOVERY_ENABLED);

        Assertions.assertNotNull(actual);
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN, actual.getTypeAsEnum());
        Assertions.assertEquals(DomibusPropertyMetadata.Usage.DOMAIN.getValue(), actual.getUsage());
        Assertions.assertTrue(actual.isWithFallback());
        Assertions.assertTrue(actual.isWritable());
    }

    @Test
    public void recoveryMaximumAgeIsADomainPropertyWithAPositiveSecondsValue() {
        DomibusPropertyMetadata actual = corePropertyMetadataManager.getKnownProperties().get(DOMIBUS_JMS_RECOVERY_RETRY_MAX_AGE);

        Assertions.assertNotNull(actual);
        Assertions.assertEquals(DomibusPropertyMetadata.Type.POSITIVE_INTEGER, actual.getTypeAsEnum());
        Assertions.assertEquals(DomibusPropertyMetadata.Usage.DOMAIN.getValue(), actual.getUsage());
        Assertions.assertTrue(actual.isWithFallback());
    }

    @Test
    public void getKnownProperties_dynamicDirectLeafTemplates() {
        Map<String, DomibusPropertyMetadata> props = corePropertyMetadataManager.getKnownProperties();

        Assertions.assertEquals(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE,
                props.get(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC).getComposableChildrenPattern());
        Assertions.assertTrue(props.containsKey(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + ".[mpcName]"));

        Assertions.assertEquals(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE,
                props.get(DOMIBUS_PROPERTY_VAULT_PROPERTY).getComposableChildrenPattern());
        Assertions.assertTrue(props.containsKey(DOMIBUS_PROPERTY_VAULT_PROPERTY + ".[propertyKey]"));

        Assertions.assertEquals(ComposableChildrenPattern.DIRECT_LEAF_TEMPLATE,
                props.get(DOMIBUS_PROPERTY_VAULT_CREDENTIALS).getComposableChildrenPattern());
        Assertions.assertTrue(props.containsKey(DOMIBUS_PROPERTY_VAULT_CREDENTIALS + ".[credentialKey]"));
    }

    @Test
    public void retryParallelPropertiesArePositiveIntegerDomainPropertiesWithFallback() {
        Map<String, DomibusPropertyMetadata> props = corePropertyMetadataManager.getKnownProperties();

        DomibusPropertyMetadata retryThreads = props.get(DOMIBUS_MSH_RETRY_THREADS);
        Assertions.assertNotNull(retryThreads);
        Assertions.assertEquals(DomibusPropertyMetadata.Type.POSITIVE_INTEGER, retryThreads.getTypeAsEnum());
        Assertions.assertEquals(DomibusPropertyMetadata.Usage.DOMAIN.getValue(), retryThreads.getUsage());
        Assertions.assertTrue(retryThreads.isWithFallback());

        DomibusPropertyMetadata helperWaitTimeout = props.get(DOMIBUS_MSH_RETRY_HELPER_WAIT_TIMEOUT_SECONDS);
        Assertions.assertNotNull(helperWaitTimeout);
        Assertions.assertEquals(DomibusPropertyMetadata.Type.POSITIVE_INTEGER, helperWaitTimeout.getTypeAsEnum());
        Assertions.assertEquals(DomibusPropertyMetadata.Usage.DOMAIN.getValue(), helperWaitTimeout.getUsage());
        Assertions.assertTrue(helperWaitTimeout.isWithFallback());

        DomibusPropertyMetadata legCacheEnabled = props.get(DOMIBUS_MSH_RETRY_LEG_CONFIGURATION_CACHE_ENABLED);
        Assertions.assertNotNull(legCacheEnabled);
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN, legCacheEnabled.getTypeAsEnum());
        Assertions.assertEquals(DomibusPropertyMetadata.Usage.DOMAIN.getValue(), legCacheEnabled.getUsage());
        Assertions.assertTrue(legCacheEnabled.isWithFallback());
    }
}
