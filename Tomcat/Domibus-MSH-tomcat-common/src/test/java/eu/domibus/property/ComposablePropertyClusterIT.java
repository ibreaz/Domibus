package eu.domibus.property;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.*;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.jms.spi.InternalJMSManager;
import eu.domibus.jms.spi.InternalJmsMessage;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.jms.Topic;

import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

public class ComposablePropertyClusterIT extends AbstractPropertyResourceIT {

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void propertyClusterCommandTasks_addChangeAndDeleteComposableChild_isolatedPerDomain() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String profileSuffix = "cluster-admin1";
        String profilePrefix = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix;
        String enabledPropertyName = profilePrefix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = profilePrefix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = profilePrefix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        List<String> notifiedDeletedProperties = new ArrayList<>();

        Assertions.assertTrue(propertyAddCommandTask.canHandle(Command.DOMIBUS_PROPERTY_ADD));
        Assertions.assertTrue(propertyChangeCommandTask.canHandle(Command.DOMIBUS_PROPERTY_CHANGE));
        Assertions.assertTrue(propertyDeleteCommandTask.canHandle(Command.DOMIBUS_PROPERTY_DELETE));

        DomibusPropertyChangeListener testListener = new DomibusPropertyChangeListener() {
            @Override
            public boolean handlesProperty(String propertyName) {
                return propertyName != null && propertyName.startsWith(profilePrefix);
            }

            @Override
            public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
                if (propertyValue == null) {
                    notifiedDeletedProperties.add(propertyName);
                }
            }
        };
        domibusPropertyChangeNotifier.addListener(testListener);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(profilePrefix);
        filter.setShowDomain(true);

        try {
            propertyAddCommandTask.execute(Map.of(
                    CommandProperty.PROPERTY_NAME, enabledPropertyName,
                    CommandProperty.PROPERTY_VALUE, Boolean.TRUE.toString()));
            propertyAddCommandTask.execute(Map.of(
                    CommandProperty.PROPERTY_NAME, expressionPropertyName,
                    CommandProperty.PROPERTY_VALUE, "cluster-expr"));

            List<String> defaultListedNames = configurationPropertyResourceHelper.getAllProperties(filter).stream()
                    .map(property -> property.getMetadata().getName())
                    .toList();
            Assertions.assertTrue(defaultListedNames.containsAll(List.of(
                    enabledPropertyName, orderPropertyName, expressionPropertyName)));
            Assertions.assertEquals("cluster-expr", configurationPropertyResourceHelper.getProperty(expressionPropertyName).getValue());
            Assertions.assertNull(configurationPropertyResourceHelper.getProperty(orderPropertyName).getValue());

            propertyChangeCommandTask.execute(Map.of(
                    CommandProperty.PROPERTY_NAME, expressionPropertyName,
                    CommandProperty.PROPERTY_VALUE, "cluster-expr-updated"));
            Assertions.assertEquals("cluster-expr-updated", configurationPropertyResourceHelper.getProperty(expressionPropertyName).getValue());

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(enabledPropertyName));
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> domibusPropertyProvider.setProperty(RED_DOMAIN, enabledPropertyName, Boolean.FALSE.toString(), true));

            domainContextProvider.setCurrentDomain(defaultDomain);
            propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, enabledPropertyName));
            propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, expressionPropertyName));

            assertDomainPropertyMissingOnDisk(defaultDomain, enabledPropertyName);
            assertDomainPropertyMissingOnDisk(defaultDomain, expressionPropertyName);
            Assertions.assertNull(domibusPropertyProvider.getProperty(expressionPropertyName));
            Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(expressionPropertyName));
            Assertions.assertTrue(configurationPropertyResourceHelper.getAllProperties(filter).isEmpty());

            notifiedDeletedProperties.clear();
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE,
                    profileSuffix,
                    Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, Boolean.TRUE.toString(),
                            DOMIBUS_SECURITY_PROFILE_ORDER, "15"),
                    true);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);

            Assertions.assertEquals(2, notifiedDeletedProperties.size(),
                    () -> "Expected delete notifications only for the 2 populated properties, but got: " + notifiedDeletedProperties);
            Assertions.assertTrue(notifiedDeletedProperties.containsAll(List.of(enabledPropertyName, orderPropertyName)));
        } finally {
            removeTestPropertyListener(testListener);
            restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
            domainContextProvider.setCurrentDomain(defaultDomain);
            reloadDefaultDomainProperties();
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void propertyClusterCommandTasks_deleteDirectLeafWithDottedSuffix_preservesOtherProperties() {
        authWithSuper();
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String deletedSuffix = "it.deleted.mail.setting";
        String keptSuffix = "it.kept.mail.setting";
        String deletedPropertyName = DOMIBUS_ALERT_MAIL + "." + deletedSuffix;
        String keptPropertyName = DOMIBUS_ALERT_MAIL + "." + keptSuffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_ALERT_MAIL);
        List<String> originalDefaultFileContent = readDomainPropertiesFileLines(defaultDomain);
        List<String> originalRedFileContent = readDomainPropertiesFileLines(RED_DOMAIN);

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setShowDomain(true);

        try {
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, deletedSuffix, Map.of(templateChildInputName, "default-deleted"), true);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, keptSuffix, Map.of(templateChildInputName, "default-kept"), true);
            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, deletedSuffix, Map.of(templateChildInputName, "red-kept"), true);

            domainContextProvider.setCurrentDomain(defaultDomain);
            propertyDeleteCommandTask.execute(Map.of(CommandProperty.PROPERTY_NAME, deletedPropertyName));
            assertDomainPropertyMissingOnDisk(defaultDomain, deletedPropertyName);
            assertDomainPropertyValuePersistedOnDisk(defaultDomain, keptPropertyName, "default-kept");
            assertDomainPropertyValuePersistedOnDisk(RED_DOMAIN, deletedPropertyName, "red-kept");

            filter.setName(keptPropertyName);
            Assertions.assertEquals(List.of(keptPropertyName),
                    configurationPropertyResourceHelper.getAllProperties(filter).stream()
                            .map(property -> property.getMetadata().getName()).toList(),
                    "Deleting a dotted leaf on a cluster node must preserve its sibling metadata");

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            filter.setName(deletedPropertyName);
            Assertions.assertEquals(List.of(deletedPropertyName),
                    configurationPropertyResourceHelper.getAllProperties(filter).stream()
                            .map(property -> property.getMetadata().getName()).toList(),
                    "Deleting on default must preserve metadata needed by red");
            Assertions.assertEquals("red-kept", configurationPropertyResourceHelper.getProperty(deletedPropertyName).getValue());
        } finally {
            try {
                for (Domain domain : List.of(defaultDomain, RED_DOMAIN)) {
                    domainContextProvider.setCurrentDomain(domain);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_ALERT_MAIL, deletedSuffix, true);
                    configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_ALERT_MAIL, keptSuffix, true);
                    Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(deletedPropertyName));
                    Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(keptPropertyName));
                }
            } finally {
                restoreDomainPropertiesFile(defaultDomain, originalDefaultFileContent);
                restoreDomainPropertiesFile(RED_DOMAIN, originalRedFileContent);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "red", "super"})
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void childPropertyLifecycle_emitsDistinctClusterCommandsForTargetScope(String scope) {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        Domain targetDomain = "red".equals(scope) ? RED_DOMAIN : defaultDomain;
        boolean domainScope = !"super".equals(scope);
        String suffix = "it-cluster-emission";
        String propertyName = DOMIBUS_ALERT_MAIL + "." + suffix;
        String templateChildInputName = getTemplateChildInputName(DOMIBUS_ALERT_MAIL);
        String profileSuffix = "it-no-cluster-emission";
        List<String> targetSnapshot = readDomainPropertiesFileLines(targetDomain);
        boolean originallyClustered = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED);
        Object originalTransport = ReflectionTestUtils.getField(jmsManager, "internalJmsManager");
        InternalJMSManager transport = Mockito.mock(InternalJMSManager.class);
        authWithSuper();

        ReflectionTestUtils.setField(jmsManager, "internalJmsManager", transport);
        try {
            setClusteredProperty(true);
            Mockito.clearInvocations(transport);
            domainContextProvider.setCurrentDomain(targetDomain);
            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_ALERT_MAIL, suffix, Map.of(templateChildInputName, "initial"), domainScope);
            if (domainScope) {
                domainContextProvider.setCurrentDomain(targetDomain.equals(defaultDomain) ? RED_DOMAIN : defaultDomain);
                domibusPropertyProvider.setProperty(targetDomain, propertyName, "updated", true);
                domainContextProvider.setCurrentDomain(targetDomain);
            } else {
                configurationPropertyResourceHelper.setPropertyValue(propertyName, false, "updated");
            }
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_ALERT_MAIL, suffix, domainScope);

            ArgumentCaptor<InternalJmsMessage> messages = ArgumentCaptor.forClass(InternalJmsMessage.class);
            Mockito.verify(transport, Mockito.times(3)).sendMessageToTopic(
                    messages.capture(), Mockito.any(Topic.class), Mockito.eq(true));
            List<InternalJmsMessage> emitted = messages.getAllValues();
            Assertions.assertEquals(List.of(Command.DOMIBUS_PROPERTY_ADD, Command.DOMIBUS_PROPERTY_CHANGE, Command.DOMIBUS_PROPERTY_DELETE),
                    emitted.stream().map(message -> message.getProperties().get(Command.COMMAND)).toList());
            for (InternalJmsMessage message : emitted) {
                Assertions.assertEquals(propertyName, message.getProperties().get(CommandProperty.PROPERTY_NAME));
                Assertions.assertEquals(domainScope ? targetDomain.getCode() : null, message.getProperties().get(MessageConstants.DOMAIN));
            }
            Assertions.assertEquals("initial", emitted.get(0).getProperties().get(CommandProperty.PROPERTY_VALUE));
            Assertions.assertEquals("updated", emitted.get(1).getProperties().get(CommandProperty.PROPERTY_VALUE));
            Assertions.assertFalse(emitted.get(2).getProperties().containsKey(CommandProperty.PROPERTY_VALUE));

            Mockito.clearInvocations(transport);
            domainTaskExecutor.submit(() -> {
                propertyAddCommandTask.execute(emitted.get(0).getProperties());
                Assertions.assertEquals("initial", domibusPropertyProvider.getProperty(propertyName));
                propertyChangeCommandTask.execute(emitted.get(1).getProperties());
                Assertions.assertEquals("updated", domibusPropertyProvider.getProperty(propertyName));

                Map<String, String> emptyValueCommand = new HashMap<>(emitted.get(1).getProperties());
                emptyValueCommand.put(CommandProperty.PROPERTY_VALUE, null);
                propertyChangeCommandTask.execute(emptyValueCommand);
                Assertions.assertEquals("", domibusPropertyProvider.getProperty(propertyName),
                        "A null command value from Oracle must restore the empty property value");
                propertyDeleteCommandTask.execute(emitted.get(2).getProperties());
                Assertions.assertNull(domibusPropertyProvider.getProperty(propertyName));
                Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));

                emptyValueCommand.put(Command.COMMAND, Command.DOMIBUS_PROPERTY_ADD);
                propertyAddCommandTask.execute(emptyValueCommand);
                Assertions.assertEquals("", domibusPropertyProvider.getProperty(propertyName));
                Assertions.assertTrue(globalPropertyMetadataManager.hasKnownProperty(propertyName),
                        "An empty child value must still create the property in the receiving scope");
                propertyDeleteCommandTask.execute(emitted.get(2).getProperties());
                Assertions.assertFalse(globalPropertyMetadataManager.hasKnownProperty(propertyName));
            }, domainScope ? targetDomain : null);
            Mockito.verifyNoInteractions(transport);

            configurationPropertyResourceHelper.createChildProperties(
                    DOMIBUS_SECURITY_PROFILE, profileSuffix, Map.of(DOMIBUS_SECURITY_PROFILE_ENABLED, "false"), true);
            configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);
            Mockito.verifyNoInteractions(transport);
        } finally {
            try {
                domainContextProvider.setCurrentDomain(targetDomain);
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_ALERT_MAIL, suffix, domainScope);
                configurationPropertyResourceHelper.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);
            } finally {
                setClusteredProperty(originallyClustered);
                ReflectionTestUtils.setField(jmsManager, "internalJmsManager", originalTransport);
                restoreDomainPropertiesFile(targetDomain, targetSnapshot);
                domainContextProvider.setCurrentDomain(defaultDomain);
                reloadDefaultDomainProperties();
            }
        }
    }
}
