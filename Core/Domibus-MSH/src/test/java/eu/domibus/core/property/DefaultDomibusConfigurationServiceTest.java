package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.DataBaseEngine;
import eu.domibus.core.jpa.DomibusOracle10gDialect;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_DIALECT;
import static eu.domibus.ext.services.DomibusPropertyManagerExt.DOMAINS_HOME;
import static org.mockito.Mockito.when;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DefaultDomibusConfigurationServiceTest {
    
    protected static final String FILE_SEPARATOR = "/";

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    PropertyRetrieveManager propertyRetrieveManager;

    @Mock
    PrimitivePropertyTypesManager primitivePropertyTypesManager;

    @Mock
    DomibusLoggerFactory domibusLoggerFactory;

    @InjectMocks
    DefaultDomibusConfigurationService defaultDomibusConfigurationService;

    @Test
    public void getConfigurationFileName() {
        Assertions.assertEquals(DomibusPropertyProvider.DOMIBUS_PROPERTY_FILE, defaultDomibusConfigurationService.getConfigurationFileName());
    }

    @Test
    public void getConfigurationFileNameDefaultDomain() {
        String domainConfigFile = "domains"+FILE_SEPARATOR+"default"+FILE_SEPARATOR+"default-domibus.properties";

        final String configurationFileName = defaultDomibusConfigurationService.getConfigurationFileName(DomainService.DEFAULT_DOMAIN);
        Assertions.assertEquals(domainConfigFile, configurationFileName);
    }

    @Test
    public void getConfigurationFileNameCustomDomain() {
        String domainConfigFile = "domains"+FILE_SEPARATOR+"custom"+FILE_SEPARATOR+"custom-domibus.properties";
        Domain domain = new Domain("custom", "My Custom Domain");

        final String configurationFileName = defaultDomibusConfigurationService.getConfigurationFileName(domain);
        Assertions.assertEquals(domainConfigFile, configurationFileName);
    }

    @Test
    public void getDomainConfigurationFileName(@Mock Domain domain) {
        String myDomain = "myDomain";
        when(domain.getCode()).thenReturn(myDomain);

        final String domainConfigurationFileName = defaultDomibusConfigurationService.getDomainConfigurationFileName(domain);
        Assertions.assertEquals(DOMAINS_HOME + FILE_SEPARATOR + "myDomain" + FILE_SEPARATOR + "myDomain-" + DomibusPropertyProvider.DOMIBUS_PROPERTY_FILE, domainConfigurationFileName);
    }

    @Test
    public void testGetDataBaseEngineWithDomibusOracle10gDialect() {
        when(propertyRetrieveManager.getInternalProperty(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_DIALECT))
                .thenReturn(DomibusOracle10gDialect.class.getName());

        DataBaseEngine result = defaultDomibusConfigurationService.getDataBaseEngine();
        Assertions.assertEquals(DataBaseEngine.ORACLE, result);
    }

    @Test
    public void testGetDataBaseEngineWithLegacyOracle10gDialect() {
        when(propertyRetrieveManager.getInternalProperty(DOMIBUS_ENTITY_MANAGER_FACTORY_JPA_PROPERTY_HIBERNATE_DIALECT))
                .thenReturn("org.hibernate.dialect.Oracle10gDialect");

        DataBaseEngine result = defaultDomibusConfigurationService.getDataBaseEngine();
        Assertions.assertEquals(DataBaseEngine.ORACLE, result);
    }
}
