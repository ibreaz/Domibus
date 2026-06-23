package eu.domibus.plugin.jms.property;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.core.property.DefaultDomibusConfigurationService;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import eu.domibus.core.property.PropertyChangeManager;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.plugin.jms.AbstractJMSPluginTestIT;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static eu.domibus.core.property.PropertyChangeManager.PROPERTY_VALUE_DELIMITER;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;

class JmsPluginPropertyManagerWriteIT extends AbstractJMSPluginTestIT {

    private static final String PROCESSING_TYPE_PROPERTY = "jmsplugin.submission.processingType.rules.rule1_eori.processingType";
    private static final String MPC_PATTERN_PROPERTY = "jmsplugin.submission.processingType.rules.rule1_eori.mpcPattern";

    @Autowired
    JmsPluginPropertyManager jmsPluginPropertyManager;

    @Autowired
    DefaultDomibusConfigurationService domibusConfigurationService;

    @Autowired
    PropertyChangeManager propertyChangeManager;

    @Autowired
    DomainContextExtService domainContextExtService;

    @Autowired
    GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Test
    void testKnownDynamicPropertyValue() throws IOException {
        final String domainDefault = "default";
        final String newProcessingTypeValue = "PUSH";
        final String newMpcPatternValue = "^.*/UPDATED/.*$";

        File propertyFile = getPropertyFile();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();

        String oldProcessingTypeValue = jmsPluginPropertyManager.getKnownPropertyValue(domainDefault, PROCESSING_TYPE_PROPERTY);
        String oldMpcPatternValue = jmsPluginPropertyManager.getKnownPropertyValue(domainDefault, MPC_PATTERN_PROPERTY);

        jmsPluginPropertyManager.setKnownPropertyValue(domainDefault, PROCESSING_TYPE_PROPERTY, newProcessingTypeValue, false);
        jmsPluginPropertyManager.setKnownPropertyValue(domainDefault, MPC_PATTERN_PROPERTY, newMpcPatternValue, false);

        String processingTypeValue = jmsPluginPropertyManager.getKnownPropertyValue(domainDefault, PROCESSING_TYPE_PROPERTY);
        String mpcPatternValue = jmsPluginPropertyManager.getKnownPropertyValue(domainDefault, MPC_PATTERN_PROPERTY);
        String persistedProcessingTypeValue = findPropertyInFile(domain.getCode() + "." + PROCESSING_TYPE_PROPERTY, propertyFile);
        String persistedMpcPatternValue = findPropertyInFile(domain.getCode() + "." + MPC_PATTERN_PROPERTY, propertyFile);

        Assertions.assertEquals(persistedProcessingTypeValue, processingTypeValue);
        Assertions.assertEquals(persistedMpcPatternValue, mpcPatternValue);
        Assertions.assertEquals(newProcessingTypeValue, processingTypeValue);
        Assertions.assertEquals(newMpcPatternValue, mpcPatternValue);

        jmsPluginPropertyManager.setKnownPropertyValue(domainDefault, PROCESSING_TYPE_PROPERTY, oldProcessingTypeValue, false);
        jmsPluginPropertyManager.setKnownPropertyValue(domainDefault, MPC_PATTERN_PROPERTY, oldMpcPatternValue, false);
    }

    @Test
    void testKnownDynamicPropertyValueTypeValidation() {
        final String invalidRegexp = "\\";

        DomibusPropertyException ex = Assertions.assertThrows(DomibusPropertyException.class,
                () -> jmsPluginPropertyManager.setKnownPropertyValue("default", MPC_PATTERN_PROPERTY, invalidRegexp, false));

        assertThat(ex.getMessage(), containsString(MPC_PATTERN_PROPERTY));
        assertThat(ex.getMessage(), containsString("type [REGEXP]"));
    }

    @Test
    void testKnownDynamicPropertyValueSetWithoutPriorLookup() throws IOException {
        final String domainDefault = "default";
        final String updatedValue = "^.*/DIRECT/.*$";

        File propertyFile = getPropertyFile();
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();
        String initialValue = findPropertyInFile(domain.getCode() + "." + MPC_PATTERN_PROPERTY, propertyFile);

        jmsPluginPropertyManager.setKnownPropertyValue(domainDefault, MPC_PATTERN_PROPERTY, updatedValue, false);

        String currentValue = jmsPluginPropertyManager.getKnownPropertyValue(domainDefault, MPC_PATTERN_PROPERTY);
        String persistedValue = findPropertyInFile(domain.getCode() + "." + MPC_PATTERN_PROPERTY, propertyFile);

        Assertions.assertEquals(updatedValue, currentValue);
        Assertions.assertEquals(updatedValue, persistedValue);

        jmsPluginPropertyManager.setKnownPropertyValue(domainDefault, MPC_PATTERN_PROPERTY, initialValue, false);
    }

    @Test
    void startupMetadataAlreadyContainsSubmissionProcessingRuleProperties() {
        Map<String, DomibusPropertyMetadata> allProperties = globalPropertyMetadataManager.getAllProperties();

        DomibusPropertyMetadata middleConcreteMetadata = allProperties.get("jmsplugin.submission.processingType.rules.rule1_eori");
        DomibusPropertyMetadata processingTypeMetadata = allProperties.get(PROCESSING_TYPE_PROPERTY);
        DomibusPropertyMetadata mpcPatternMetadata = allProperties.get(MPC_PATTERN_PROPERTY);

        Assertions.assertNotNull(middleConcreteMetadata);
        Assertions.assertEquals("jmsplugin.submission.processingType.rules", middleConcreteMetadata.getParentName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), middleConcreteMetadata.getType());
        Assertions.assertFalse(middleConcreteMetadata.isWritable());
        Assertions.assertFalse(middleConcreteMetadata.isComposable());

        Assertions.assertNotNull(processingTypeMetadata);
        Assertions.assertEquals("jmsplugin.submission.processingType.rules", processingTypeMetadata.getParentName());
        Assertions.assertEquals("rule1_eori.processingType", processingTypeMetadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.STRING.name(), processingTypeMetadata.getType());
        Assertions.assertTrue(processingTypeMetadata.isWritable());
        Assertions.assertFalse(processingTypeMetadata.isComposable());

        Assertions.assertNotNull(mpcPatternMetadata);
        Assertions.assertEquals("jmsplugin.submission.processingType.rules", mpcPatternMetadata.getParentName());
        Assertions.assertEquals("rule1_eori.mpcPattern", mpcPatternMetadata.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.REGEXP.name(), mpcPatternMetadata.getType());
        Assertions.assertTrue(mpcPatternMetadata.isWritable());
        Assertions.assertFalse(mpcPatternMetadata.isComposable());
    }

    private File getPropertyFile() {
        DomainDTO domain = domainContextExtService.getCurrentDomainSafely();
        String configurationFileName = jmsPluginPropertyManager.getConfigurationFileName(domain).get();
        String fullName = domibusConfigurationService.getConfigLocation() + File.separator + configurationFileName;
        return new File(fullName);
    }

    private String findPropertyInFile(String propertyName, File propertyFile) throws IOException {
        List<String> lines = Files.readAllLines(propertyFile.toPath());
        int lineNr = propertyChangeManager.findLineWithProperty(propertyName, lines);
        if (lineNr >= 0) {
            String persistedProperty = lines.get(lineNr);
            return StringUtils.substringAfter(persistedProperty, PROPERTY_VALUE_DELIMITER);
        }
        return null;
    }
}