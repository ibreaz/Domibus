package eu.domibus.core.property;

import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTIES_PASSWORD_POLICY_PATTERN;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class DomibusPropertyValidatorServiceTest {

    @InjectMocks
    private DomibusPropertyValidatorService domibusPropertyValidatorService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DomainService domainService;

    @Mock
    private DomibusTaskExecutor domibusTaskExecutor;

    @Mock
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    private SmartRetryService smartRetryService;

    @Mock
    private ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    @Test
    void validatePropertiesPasswordPolicy_ignoresWellFormedComposableTemplatesOnly() {
        String regex = "^[A-Za-z0-9]+$";
        Map<String, DomibusPropertyMetadata> properties = new LinkedHashMap<>();
        properties.put("wsplugin.push.rules.[ruleName].password", passwordProperty("wsplugin.push.rules.[ruleName].password"));
        properties.put("wsplugin.push.rules.]ruleName[.password", passwordProperty("wsplugin.push.rules.]ruleName[.password"));

        when(domibusPropertyProvider.getProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_PATTERN)).thenReturn(regex);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE)).thenReturn(false);
        when(globalPropertyMetadataManager.getAllProperties()).thenReturn(properties);
        when(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("wsplugin.push.rules.[ruleName].password")).thenReturn(true);
        when(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("wsplugin.push.rules.]ruleName[.password")).thenReturn(false);
        when(domibusPropertyProvider.getProperty("wsplugin.push.rules.]ruleName[.password")).thenReturn("invalid-password");

        domibusPropertyValidatorService.validatePropertiesPasswordPolicy();

        verify(domibusPropertyProvider, never()).getProperty("wsplugin.push.rules.[ruleName].password");
        verify(domibusPropertyProvider).getProperty("wsplugin.push.rules.]ruleName[.password");
    }

    @Test
    void passwordMatchesPasswordPolicy_blankPasswordIsAccepted() {
        Assertions.assertTrue(domibusPropertyValidatorService.passwordMatchesPasswordPolicy("", Pattern.compile(".*")));
    }

    private DomibusPropertyMetadata passwordProperty(String name) {
        DomibusPropertyMetadata propertyMetadata = DomibusPropertyMetadata.getGlobalProperty(name, DomibusPropertyMetadata.Type.PASSWORD);
        propertyMetadata.setWritable(true);
        return propertyMetadata;
    }
}