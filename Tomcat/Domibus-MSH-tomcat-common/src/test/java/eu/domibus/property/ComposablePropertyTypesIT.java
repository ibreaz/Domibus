package eu.domibus.property;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_PRIORITY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_FORMAT_SQL;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_VAULT_PROPERTY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILE;

public class ComposablePropertyTypesIT extends AbstractTomcatTestIT {

    @Autowired
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Test
    void directChildren_areResolved() {
        String propertyName = DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_FORMAT_SQL;

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY, metadata.getParentName());
        Assertions.assertEquals("hibernate.format_sql", metadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), metadata.getType());
    }

    @Test
    void concreteKeyedChildren_areResolved() {
        String propertyName = DOMIBUS_SECURITY_PROFILE + ".rsa.enabled";

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, metadata.getParentName());
        Assertions.assertEquals("rsa.enabled", metadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), metadata.getType());
    }

    @Test
    void directLeafTemplates_areResolved() {
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + ".MPC_NAME";

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, metadata.getParentName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.NUMERIC.name(), metadata.getType());
    }

    @Test
    void concreteKeyedRuntimeChildren_areResolved() {
        String propertyName = DOMIBUS_DISPATCHER_PRIORITY + ".rule1.value";

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(DOMIBUS_DISPATCHER_PRIORITY, metadata.getParentName());
        Assertions.assertEquals("rule1.value", metadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.NUMERIC.name(), metadata.getType());
    }

    @Test
    void directLeafVaultTemplates_areResolved() {
        String propertyName = DOMIBUS_PROPERTY_VAULT_PROPERTY + ".managedKey";

        DomibusPropertyMetadata metadata = globalPropertyMetadataManager.getPropertyMetadata(propertyName);

        Assertions.assertNotNull(metadata);
        Assertions.assertEquals(DOMIBUS_PROPERTY_VAULT_PROPERTY, metadata.getParentName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), metadata.getType());
    }
}