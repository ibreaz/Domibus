package eu.domibus.plugin.fs.property;

import eu.domibus.ext.exceptions.DomibusPropertyExtException;
import eu.domibus.ext.services.*;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class FSPluginPropertiesTest {

    @Mock
    protected PasswordEncryptionExtService pluginPasswordEncryptionService;

    @Mock
    protected DomainExtService domainExtService;

    @Mock
    protected DomibusConfigurationExtService domibusConfigurationExtService;

    @Mock
    DomainContextExtService domainContextExtService;

    @InjectMocks
    @Mock
    protected FSPluginPropertiesMetadataManagerImpl fsPluginPropertiesMetadataManager;

    @Mock
    DomibusPropertyExtService domibusPropertyExtService;

    @InjectMocks
    FSPluginProperties fsPluginProperties;


    @Test
    public void testHasKnownProperty() {
        final String propertyName = "fsplugin.messages.location";

        final Boolean isKnownProperty = fsPluginPropertiesMetadataManager.hasKnownProperty(propertyName);
        Assertions.assertEquals(true, isKnownProperty);

        final Boolean isKnownFSProperty = fsPluginProperties.hasKnownProperty(propertyName);
        Assertions.assertEquals(true, isKnownFSProperty);
    }


    @Test
    public void testUnknownProperty() {
        final String propertyName = "fsplugin.messages.location.unknown";


        final Boolean isKnownFSProperty = fsPluginProperties.hasKnownProperty(propertyName);
        Assertions.assertEquals(false, isKnownFSProperty);
 
        String value = fsPluginProperties.getKnownPropertyValue("default", propertyName);
        Assertions.assertTrue(StringUtils.isBlank(value));
    }

}
