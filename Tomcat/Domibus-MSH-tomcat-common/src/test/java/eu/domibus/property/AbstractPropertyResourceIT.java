package eu.domibus.property;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.cluster.CommandExecutorService;
import eu.domibus.api.cluster.CommandService;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.*;
import eu.domibus.core.property.DomibusPropertyResourceHelperImpl;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import eu.domibus.core.property.PropertyAddCommandTask;
import eu.domibus.core.property.PropertyChangeCommandTask;
import eu.domibus.core.property.PropertyDeleteCommandTask;
import eu.domibus.core.property.encryption.PasswordEncryptionContextFactory;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

public abstract class AbstractPropertyResourceIT extends AbstractTomcatTestIT {

    protected static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AbstractPropertyResourceIT.class);
    protected static final String DEFAULT_DOMAIN_PREFIX = "default.";
    protected static final String DEFAULT_DOMAIN_PROPERTIES_RESOURCE = "domains/default/default-domibus.properties";
    protected static final Domain RED_DOMAIN = new Domain("red", "Red");
    protected static final List<String> DISPATCHER_PRIORITY_RULE_NAMES = List.of("rule1", "rule2");

    @Autowired
    protected DomibusPropertyResourceHelperImpl configurationPropertyResourceHelper;

    @Autowired
    protected GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Autowired
    protected DomibusPropertyManager domibusPropertyProvider;

    @Autowired
    protected DomibusConfigurationService domibusConfigurationService;

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    protected PropertyAddCommandTask propertyAddCommandTask;

    @Autowired
    protected PropertyChangeCommandTask propertyChangeCommandTask;

    @Autowired
    protected PropertyDeleteCommandTask propertyDeleteCommandTask;

    @Autowired
    protected DomibusPropertyChangeNotifier domibusPropertyChangeNotifier;

    @Autowired
    protected CommandService commandService;

    @Autowired
    protected CommandExecutorService commandExecutorService;

    @Autowired
    protected JMSManager jmsManager;

    @Autowired
    protected PasswordEncryptionContextFactory passwordEncryptionContextFactory;

    @BeforeAll
    public static void setUp() {
        Locale.setDefault(Locale.ROOT);
    }

    protected DomibusPropertyChangeListener rejectingPropertyListener(String rejectedPropertyName) {
        return new SinglePropertyListener(rejectedPropertyName) {

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                throw new DomibusPropertyException("IT listener rejected " + propertyName);
            }
        };
    }

    @SuppressWarnings("unchecked")
    protected void removeTestPropertyListener(DomibusPropertyChangeListener listener) {
        List<DomibusPropertyChangeListener> listeners =
                (List<DomibusPropertyChangeListener>) ReflectionTestUtils.getField(domibusPropertyChangeNotifier, "allPropertyChangeListeners");
        Objects.requireNonNull(listeners).remove(listener);
    }

    protected String getTemplateChildInputName(String parentPropertyName) {
        return configurationPropertyResourceHelper.getChildrenPropertyMetadata(parentPropertyName).stream()
                .map(DomibusPropertyMetadata::getChildName)
                .filter(Objects::nonNull)
                .filter(childName -> childName.contains("["))
                .findFirst()
                .orElseThrow();
    }

    protected String getDispatcherPriorityPropertyName(String ruleName, String suffix) {
        return DOMIBUS_DISPATCHER_PRIORITY + "." + ruleName + "." + suffix;
    }

    protected void reloadDefaultDomainProperties() {
        domibusPropertyProvider.loadProperties(domainContextProvider.getCurrentDomain());
    }

    protected void reloadDefaultDomainPropertiesFromDisk() {
        domibusPropertyProvider.removeProperties(domainContextProvider.getCurrentDomain());
        domibusPropertyProvider.loadProperties(domainContextProvider.getCurrentDomain());
    }

    protected Path getDefaultDomainPropertiesPath() {
        return Paths.get(domibusConfigurationService.getConfigLocation(), DEFAULT_DOMAIN_PROPERTIES_RESOURCE);
    }

    protected void assertPropertyValuePersistedOnDisk(String propertyName, String expectedValue) {
        Properties properties = loadDefaultDomainPropertiesFromDisk();
        String actualValue = properties.getProperty(DEFAULT_DOMAIN_PREFIX + propertyName);
        Assertions.assertEquals(expectedValue, actualValue);
    }

    protected void assertDomainPropertyValuePersistedOnDisk(Domain domain, String propertyName, String expectedValue) {
        Properties properties = loadDomainPropertiesFromDisk(domain);
        String actualValue = properties.getProperty(domain.getCode() + "." + propertyName);
        Assertions.assertEquals(expectedValue, actualValue);
    }

    protected void assertDomainPropertyMissingOnDisk(Domain domain, String propertyName) {
        Properties properties = loadDomainPropertiesFromDisk(domain);
        Assertions.assertNull(properties.getProperty(domain.getCode() + "." + propertyName));
    }

    protected Properties loadDefaultDomainPropertiesFromDisk() {
        return loadDomainPropertiesFromDisk(domainContextProvider.getCurrentDomainSafely());
    }

    protected Properties loadDomainPropertiesFromDisk(Domain domain) {
        Properties properties = new Properties();
        try (InputStream inputStream = Files.newInputStream(getDomainPropertiesFile(domain).toPath())) {
            properties.load(inputStream);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read domain properties from disk for domain " + domain, e);
        }
        return properties;
    }

    protected List<String> readDefaultDomainPropertiesFileLines() {
        return readDomainPropertiesFileLines(domainContextProvider.getCurrentDomainSafely());
    }

    protected List<String> readDomainPropertiesFileLines(Domain domain) {
        try {
            return Files.readAllLines(getDomainPropertiesFile(domain).toPath());
        } catch (IOException e) {
            throw new IllegalStateException("Could not snapshot domain properties from disk for domain " + domain, e);
        }
    }

    protected void restoreDefaultDomainPropertiesFile(List<String> originalFileContent) {
        restoreDomainPropertiesFile(domainContextProvider.getCurrentDomainSafely(), originalFileContent);
    }

    protected void restoreDomainPropertiesFile(Domain domain, List<String> originalFileContent) {
        try {
            Files.write(getDomainPropertiesFile(domain).toPath(), originalFileContent);
            domibusPropertyProvider.removeProperties(domain);
            domibusPropertyProvider.loadProperties(domain);
        } catch (IOException e) {
            throw new IllegalStateException("Could not restore domain properties on disk for domain " + domain, e);
        }
    }

    protected File getDomainPropertiesFile(Domain domain) {
        String configurationFileName = domibusConfigurationService.getConfigurationFileName(domain);
        Path fullName = Paths.get(domibusConfigurationService.getConfigLocation(), configurationFileName);
        return fullName.toFile();
    }

    protected abstract static class SinglePropertyListener implements DomibusPropertyChangeListener {
        private final String propertyName;

        protected SinglePropertyListener(String propertyName) {
            this.propertyName = propertyName;
        }

        @Override
        public boolean handlesProperty(String candidate) {
            return propertyName.equals(candidate);
        }
    }
}
