package eu.domibus.property;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.*;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpiException;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.util.DomibusEncryptionException;
import eu.domibus.jms.spi.InternalJMSManager;
import eu.domibus.jms.spi.InternalJmsMessage;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.jms.Topic;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

public class ComposablePropertyRollbackIT extends AbstractPropertyResourceIT {

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_encryptionFailure_cleansMetadataAndPreservesOtherDomain(boolean otherDomain, boolean decryptPassword) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-encryption-failure";
        String prefix = DOMIBUS_SECURITY_PROFILE + "." + suffix;
        String passwordChild = decryptPassword ? DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_DECRYPT_PASSWORD
                : DOMIBUS_SECURITY_PROFILE_KEY_PRIVATE_SIGN_PASSWORD;
        String passwordProperty = prefix + "." + passwordChild;
        String enabledProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        Map<String, String> values = new LinkedHashMap<>();
        values.put(passwordChild, "it-password");
        values.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        DomibusConfigurationManagerSpi originalRepository = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        DomibusConfigurationManagerSpi repository = Mockito.spy(originalRepository);
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(prefix);
        filter.setShowDomain(true);
        try {
            if (otherDomain) {
                domainContextProvider.setCurrentDomain(RED_DOMAIN);
                configurationPropertyResourceHelper.createChildProperties(
                        DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
                domainContextProvider.setCurrentDomain(defaultDomain);
            }
            DomibusPropertyMetadata sharedMetadata = globalPropertyMetadataManager.getAllProperties().get(passwordProperty);
            propertyChangeManager.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE, "true", false);
            propertyChangeManager.setInternalOrExternalProperty(defaultDomain, DOMIBUS_PASSWORD_ENCRYPTION_PROPERTIES, passwordProperty, false);
            String keyLocation = passwordEncryptionContextFactory.getPasswordEncryptionContext(defaultDomain).getEncryptedKeyLocation();
            Assertions.assertTrue(originalRepository.exists(keyLocation), "The existing encryption fixture must support the subsequent retry");
            Mockito.doReturn(false).when(repository).exists(keyLocation);
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", repository);

            DomibusEncryptionException failure = Assertions.assertThrows(DomibusEncryptionException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true));
            LOG.info("Expected encryption failure for first child [{}], shared with another domain [{}]", passwordProperty, otherDomain, failure);
            Assertions.assertTrue(failure.getMessage().contains("Could not find encrypted key"));
            assertDomainPropertyMissingOnDisk(defaultDomain, passwordProperty);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(passwordProperty));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            if (otherDomain) {
                Assertions.assertNotNull(sharedMetadata);
                Assertions.assertSame(sharedMetadata, globalPropertyMetadataManager.getAllProperties().get(passwordProperty),
                        "Failed Add must retain the shared child metadata used by red");
            } else {
                Assertions.assertTrue(globalPropertyMetadataManager.getAllProperties().keySet().stream()
                                .noneMatch(name -> name.equals(prefix) || name.startsWith(prefix + ".")),
                        "Failed encryption before the first write must remove all newly materialized child metadata");
            }
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, passwordProperty);
            if (otherDomain) {
                Assertions.assertFalse(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
                Assertions.assertEquals("false", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
                assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, enabledProperty, "false");
            } else {
                Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            }
            domainContextProvider.setCurrentDomain(defaultDomain);
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true);
            Assertions.assertEquals("it-password", configurationPropertyResourceHelper.getPasswordProperty(passwordProperty));
            Assertions.assertEquals("17", configurationPropertyResourceHelper.getProperty(orderProperty).getValue());
        } finally {
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
                }
                domainContextProvider.setCurrentDomain(defaultDomain);
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE));
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, DOMIBUS_PASSWORD_ENCRYPTION_PROPERTIES));
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void propertyChange_inheritedValue_preservesAbsentDomainOverride(boolean deleting) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "MPC_NAME";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        String defaultValue = domibusPropertyProvider.getProperty(defaultDomain, propertyName);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        List<String> observedValues = new ArrayList<>();
        DomibusPropertyChangeListener observer = new SinglePropertyListener(propertyName) {

            @Override
            public void propertyValueChanged(String domainCode, String name, String value) {
                observedValues.add(value);
                Assertions.assertEquals(value, domibusPropertyProvider.getProperty(name));
            }
        };
        try {
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
            Assertions.assertEquals("1", domibusPropertyProvider.getProperty(propertyName));
            domibusPropertyChangeNotifier.addListener(observer);
            domibusPropertyChangeNotifier.addListener(rejectingListener);
            if (deleting) {
                Assertions.assertDoesNotThrow(() -> configurationPropertyResourceHelper.deleteChildProperties(
                                DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix, true),
                        "A fallback value is not a domain override to delete or notify");
            } else {
                DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                        () -> configurationPropertyResourceHelper.setPropertyValue(propertyName, true, "7"));
                LOG.info("Expected rejection of domain override for inherited property [{}]", propertyName, failure);
                Assertions.assertEquals("IT listener rejected " + propertyName, failure.getMessage());
            }
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
            Assertions.assertEquals("1", domibusPropertyProvider.getProperty(propertyName));
            Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            Assertions.assertEquals(deleting ? List.of() : List.of("7", "1"), observedValues);
            Assertions.assertEquals(defaultValue, domibusPropertyProvider.getProperty(defaultDomain, propertyName));
        } finally {
            removeTestPropertyListener(observer);
            removeTestPropertyListener(rejectingListener);
            try {
                domainContextProvider.setCurrentDomain(RED_DOMAIN);
                propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, propertyName));
            } finally {
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_failure_leavesNoPropertyAndAllowsRetry(boolean rejectBroadcast) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-mpc";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC);
        List<String> originalFileContent = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        boolean originallyClustered = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);
        Object originalTransport = ReflectionTestUtils.getField(jmsManager, "internalJmsManager");
        InternalJMSManager transport = Mockito.mock(InternalJMSManager.class);
        IllegalStateException transportFailure = new IllegalStateException("IT broker rejected property addition");
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(propertyName);
        filter.setShowDomain(true);

        ReflectionTestUtils.setField(jmsManager, "internalJmsManager", transport);
        try {
            setClusteredProperty(true);
            if (rejectBroadcast) {
                Mockito.doThrow(transportFailure).when(transport).sendMessageToTopic(
                        Mockito.any(InternalJmsMessage.class), Mockito.any(Topic.class), Mockito.eq(true));
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }
            DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(
                            DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix,
                            Map.of(templateChildInputName, "5"), true));
            LOG.info("Expected rejection while creating property [{}], broadcast failure [{}]", propertyName, rejectBroadcast, failure);
            if (rejectBroadcast) {
                Assertions.assertSame(transportFailure, ExceptionUtils.throwableOfType(failure, IllegalStateException.class));
            } else {
                Assertions.assertEquals("IT listener rejected " + propertyName, failure.getMessage());
            }
            assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());

            removeTestPropertyListener(rejectingListener);
            Mockito.reset(transport);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix,
                    Map.of(templateChildInputName, "5"), true);
            Assertions.assertEquals("5", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "5");
        } finally {
            removeTestPropertyListener(rejectingListener);
            Mockito.reset(transport);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix, true);
            } finally {
                setClusteredProperty(originallyClustered);
                ReflectionTestUtils.setField(jmsManager, "internalJmsManager", originalTransport);
                restoreDomainPropertiesFile(defaultDomain, originalFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {Command.DOMIBUS_PROPERTY_ADD, Command.DOMIBUS_PROPERTY_DELETE, Command.DOMIBUS_PROPERTY_CHANGE})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void propertyClusterCommand_listenerFailure_retainsCommandForRetry(String commandName) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-retry-mpc";
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC);
        String targetServer = "it-property-retry";
        List<String> originalFileContent = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        boolean adding = Command.DOMIBUS_PROPERTY_ADD.equals(commandName);
        boolean deleting = Command.DOMIBUS_PROPERTY_DELETE.equals(commandName);

        try {
            if (!adding) {
                configurationPropertyResourceHelper.createChildProperties(
                        DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix,
                        Map.of(templateChildInputName, "5"), true);
            }
            commandService.createClusterCommand(commandName, targetServer, Map.of(
                    CommandProperty.ORIGIN_SERVER, "it-remote-property-origin",
                    CommandProperty.PROPERTY_NAME, propertyName,
                    CommandProperty.PROPERTY_VALUE, "7"));
            List<Command> originalCommands = commandService.findCommandsByServerName(targetServer);
            Assertions.assertEquals(1, originalCommands.size());
            Long commandId = originalCommands.get(0).getEntityId();
            domibusPropertyChangeNotifier.addListener(rejectingListener);

            executeInTransaction(() -> commandExecutorService.executeCommands(targetServer));

            List<Command> pendingCommands = commandService.findCommandsByServerName(targetServer);
            Assertions.assertEquals(List.of(commandId), pendingCommands.stream().map(Command::getEntityId).toList(),
                    "A rejected cluster command must remain persisted for retry");
            if (!adding) {
                assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "5");
                Assertions.assertEquals("5", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
            } else {
                assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
                Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            }
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);

            removeTestPropertyListener(rejectingListener);
            executeInTransaction(() -> commandExecutorService.executeCommands(targetServer));
            Assertions.assertTrue(commandService.findCommandsByServerName(targetServer).isEmpty());
            if (deleting) {
                assertDomainPropertyMissingOnDisk(defaultDomain, propertyName);
                Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            } else {
                assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "7");
                Assertions.assertEquals("7", configurationPropertyResourceHelper.getProperty(propertyName).getValue());
            }
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
        } finally {
            removeTestPropertyListener(rejectingListener);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(
                        DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC, suffix, true);
                for (Command pendingCommand : commandService.findCommandsByServerName(targetServer)) {
                    executeInTransaction(() -> commandService.deleteCommand(pendingCommand.getEntityId()));
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, originalFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createChildProperties_failure_restoresWholeGroupAndAllowsRetry(boolean rejectPersistence) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-profile-group";
        String prefix = DOMIBUS_SECURITY_PROFILE + "." + suffix;
        String enabledProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        Map<String, String> values = new LinkedHashMap<>();
        values.put(DOMIBUS_SECURITY_PROFILE_ENABLED, "true");
        values.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(orderProperty);
        DomibusConfigurationManagerSpi originalRepository = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        DomibusConfigurationManagerSpi repository = Mockito.spy(originalRepository);
        DomibusConfigurationManagerSpiException persistenceFailure =
                new DomibusConfigurationManagerSpiException("IT repository rejected second group property");
        AtomicInteger writes = new AtomicInteger();
        List<String> observedEnabledValues = new ArrayList<>();
        DomibusPropertyChangeListener observingListener = new SinglePropertyListener(enabledProperty) {

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                observedEnabledValues.add(domibusPropertyProvider.getProperty(propertyName));
            }
        };
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(prefix);
        filter.setShowDomain(true);

        try {
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
            domainContextProvider.setCurrentDomain(defaultDomain);
            domibusPropertyChangeNotifier.addListener(observingListener);
            if (rejectPersistence) {
                Mockito.doAnswer(invocation -> {
                    DomibusResource resource = invocation.getArgument(0);
                    if (resource.getLocation().endsWith(DEFAULT_DOMAIN_PROPERTIES_RESOURCE) && writes.incrementAndGet() == 2) {
                        throw persistenceFailure;
                    }
                    return invocation.callRealMethod();
                }).when(repository).storeResource(Mockito.any(DomibusResource.class));
                ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", repository);
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }

            RuntimeException failure = Assertions.assertThrows(RuntimeException.class,
                    () -> configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true));
            LOG.info("Expected rejection of the second property in group [{}], persistence failure [{}]", prefix, rejectPersistence, failure);
            if (rejectPersistence) {
                Assertions.assertSame(persistenceFailure,
                        ExceptionUtils.throwableOfType(failure, DomibusConfigurationManagerSpiException.class));
            } else {
                Assertions.assertInstanceOf(DomibusPropertyException.class, failure);
                Assertions.assertEquals("IT listener rejected " + orderProperty, failure.getMessage());
            }
            assertDomainPropertyMissingOnDisk(defaultDomain, enabledProperty);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledProperty));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertEquals(rejectPersistence ? Collections.singletonList(null) : Arrays.asList("true", null), observedEnabledValues,
                    "A listener that observed the new group must be notified of its removal after rollback");

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertEquals("false", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, enabledProperty, "false");
            domainContextProvider.setCurrentDomain(defaultDomain);
            removeTestPropertyListener(rejectingListener);
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true);
            Assertions.assertEquals("true", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            Assertions.assertEquals("17", configurationPropertyResourceHelper.getProperty(orderProperty).getValue());
        } finally {
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            removeTestPropertyListener(rejectingListener);
            removeTestPropertyListener(observingListener);
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void deleteChildProperties_failure_restoresWholeGroupAndAllowsRetry(boolean rejectPersistence) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-delete-group";
        String prefix = DOMIBUS_SECURITY_PROFILE + "." + suffix;
        String enabledProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = prefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        Map<String, String> values = new LinkedHashMap<>();
        values.put(DOMIBUS_SECURITY_PROFILE_ENABLED, "false");
        values.put(DOMIBUS_SECURITY_PROFILE_ORDER, "17");
        List<String> defaultSnapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> redSnapshot = readDomainPropertiesFileLines(RED_DOMAIN);
        DomibusConfigurationManagerSpi originalRepository = DomibusConfigurationManagerSpiProvider.getConfigurationProvider();
        DomibusConfigurationManagerSpi repository = Mockito.spy(originalRepository);
        DomibusConfigurationManagerSpiException persistenceFailure =
                new DomibusConfigurationManagerSpiException("IT repository rejected second group deletion");
        AtomicInteger deletions = new AtomicInteger();
        AtomicInteger writes = new AtomicInteger();
        DomibusPropertyException listenerFailure = new DomibusPropertyException("IT listener rejected second group deletion");
        DomibusPropertyChangeListener rejectingListener = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String propertyName) {
                return enabledProperty.equals(propertyName) || orderProperty.equals(propertyName);
            }

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                if (propertyValue == null && deletions.incrementAndGet() == 2) {
                    throw listenerFailure;
                }
            }
        };
        try {
            configurationPropertyResourceHelper.createChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, values, true);
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "true"), true);
            domainContextProvider.setCurrentDomain(defaultDomain);
            if (rejectPersistence) {
                Mockito.doAnswer(invocation -> {
                    DomibusResource resource = invocation.getArgument(0);
                    if (resource.getLocation().endsWith(DEFAULT_DOMAIN_PROPERTIES_RESOURCE) && writes.incrementAndGet() == 2) {
                        throw persistenceFailure;
                    }
                    return invocation.callRealMethod();
                }).when(repository).storeResource(Mockito.any(DomibusResource.class));
                ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", repository);
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }

            RuntimeException failure = Assertions.assertThrows(RuntimeException.class,
                    () -> configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true));
            LOG.info("Expected rejection of second deletion in group [{}], persistence failure [{}]", prefix, rejectPersistence, failure);
            if (rejectPersistence) {
                Assertions.assertSame(persistenceFailure,
                        ExceptionUtils.throwableOfType(failure, DomibusConfigurationManagerSpiException.class));
            } else {
                Assertions.assertSame(listenerFailure, failure);
            }
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, enabledProperty, "false");
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, orderProperty, "17");
            Assertions.assertEquals("false", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            Assertions.assertEquals("17", configurationPropertyResourceHelper.getProperty(orderProperty).getValue());
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertEquals("true", configurationPropertyResourceHelper.getProperty(enabledProperty).getValue());
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, enabledProperty, "true");
            domainContextProvider.setCurrentDomain(defaultDomain);

            removeTestPropertyListener(rejectingListener);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
            assertDomainPropertyMissingOnDisk(defaultDomain, enabledProperty);
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledProperty));
        } finally {
            ReflectionTestUtils.setField(DomibusConfigurationManagerSpiProvider.class, "configurationProvider", originalRepository);
            removeTestPropertyListener(rejectingListener);
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, defaultSnapshot);
                restoreDomainPropertiesFile(RED_DOMAIN, redSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void propertyChange_failure_restoresListenerState(boolean deleting, boolean rejectBroadcast) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String parent = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC;
        String suffix = "it-listener-rollback";
        String propertyName = parent + "." + suffix;
        List<String> snapshot = readDomainPropertiesFileLines(defaultDomain);
        List<String> observedValues = new ArrayList<>();
        DomibusPropertyChangeListener observer = new SinglePropertyListener(propertyName) {

            @Override
            public void propertyValueChanged(String domainCode, String name, String value) {
                observedValues.add(value);
                Assertions.assertEquals(value, domibusPropertyProvider.getProperty(name),
                        "Listeners must observe the restored provider state during rollback");
            }
        };
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(propertyName);
        boolean originallyClustered = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);
        Object originalTransport = ReflectionTestUtils.getField(jmsManager, "internalJmsManager");
        InternalJMSManager transport = Mockito.mock(InternalJMSManager.class);
        IllegalStateException transportFailure = new IllegalStateException("IT broker rejected property change");
        ReflectionTestUtils.setField(jmsManager, "internalJmsManager", transport);
        try {
            setClusteredProperty(true);
            configurationPropertyResourceHelper.createChildProperties(
                    parent, suffix, Map.of(getTemplateChildInputName(parent), "5"), true);
            Mockito.clearInvocations(transport);
            domibusPropertyChangeNotifier.addListener(observer);
            if (rejectBroadcast) {
                Mockito.doThrow(transportFailure).when(transport).sendMessageToTopic(
                        Mockito.any(InternalJmsMessage.class), Mockito.any(Topic.class), Mockito.eq(true));
            } else {
                domibusPropertyChangeNotifier.addListener(rejectingListener);
            }
            DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class, () -> {
                if (deleting) {
                    configurationPropertyResourceHelper.deleteChildProperties(parent, suffix, true);
                } else {
                    configurationPropertyResourceHelper.setPropertyValue(propertyName, true, "7");
                }
            });
            LOG.info("Expected property rejection: deleting [{}], broadcast failure [{}]", deleting, rejectBroadcast, failure);
            if (rejectBroadcast) {
                Assertions.assertSame(transportFailure, ExceptionUtils.throwableOfType(failure, IllegalStateException.class));
            } else {
                Assertions.assertEquals("IT listener rejected " + propertyName, failure.getMessage());
            }
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, propertyName, "5");
            Assertions.assertEquals("5", domibusPropertyProvider.getProperty(propertyName));
            Assertions.assertEquals(Arrays.asList(deleting ? null : "7", "5"), observedValues,
                    "Listeners that applied a rejected change must receive the restored value");
            Mockito.verify(transport, Mockito.times(rejectBroadcast ? 1 : 0)).sendMessageToTopic(
                    Mockito.any(InternalJmsMessage.class), Mockito.any(Topic.class), Mockito.eq(true));
            assertDomainPropertyMissingOnDisk(RED_DOMAIN, propertyName);
        } finally {
            removeTestPropertyListener(observer);
            removeTestPropertyListener(rejectingListener);
            Mockito.reset(transport);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(parent, suffix, true);
            } finally {
                setClusteredProperty(originallyClustered);
                ReflectionTestUtils.setField(jmsManager, "internalJmsManager", originalTransport);
                restoreDomainPropertiesFile(defaultDomain, snapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void setProperty_listenerFailure_restoresAbsentSibling() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String suffix = "it-rejected-sibling";
        String enabledProperty = DOMIBUS_SECURITY_PROFILE + "." + suffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderProperty = DOMIBUS_SECURITY_PROFILE + "." + suffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        List<String> originalFileContent = readDomainPropertiesFileLines(defaultDomain);
        DomibusPropertyChangeListener rejectingListener = rejectingPropertyListener(orderProperty);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, suffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
            Assertions.assertNull(domibusPropertyProvider.getProperty(orderProperty));
            domibusPropertyChangeNotifier.addListener(rejectingListener);

            DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                    () -> configurationPropertyResourceHelper.setPropertyValue(orderProperty, true, "17"));
            LOG.info("Expected rejection while setting previously unset sibling [{}]", orderProperty, failure);
            Assertions.assertEquals("IT listener rejected " + orderProperty, failure.getMessage());
            assertDomainPropertyMissingOnDisk(defaultDomain, orderProperty);
            Assertions.assertNull(domibusPropertyProvider.getProperty(orderProperty));
            Assertions.assertEquals("false", domibusPropertyProvider.getProperty(enabledProperty));

            removeTestPropertyListener(rejectingListener);
            configurationPropertyResourceHelper.setPropertyValue(orderProperty, true, "17");
            Assertions.assertEquals("17", domibusPropertyProvider.getProperty(orderProperty));
        } finally {
            removeTestPropertyListener(rejectingListener);
            try {
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, suffix, true);
            } finally {
                restoreDomainPropertiesFile(defaultDomain, originalFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }
}
