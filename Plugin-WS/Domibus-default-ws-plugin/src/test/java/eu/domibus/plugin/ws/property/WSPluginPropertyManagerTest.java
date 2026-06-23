package eu.domibus.plugin.ws.property;

import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.services.DomainExtService;
import eu.domibus.ext.services.DomibusConfigurationExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.plugin.ws.property.listeners.MtomEnabledChangeListener;
import eu.domibus.plugin.ws.property.listeners.SchemaValidationEnabledChangeListener;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Map;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginPropertyManagerTest {

    @InjectMocks
    @Mock
    WSPluginPropertyManager wsPluginPropertyManager;

    @Mock
    SchemaValidationEnabledChangeListener schemaValidationEnabledChangeListener;

    @Mock
    MtomEnabledChangeListener mtomEnabledChangeListener;

    @Mock
    DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    DomainExtService domainExtService;

    @Mock
    DomibusConfigurationExtService domibusConfigurationExtService;

    @Test
    @Disabled("EDELIVERY-16641")
    public void getKnownProperties() {
        Map<String, DomibusPropertyMetadataDTO> properties = wsPluginPropertyManager.getKnownProperties();
        Assertions.assertTrue(properties.containsKey(WSPluginPropertyManager.SCHEMA_VALIDATION_ENABLED_PROPERTY));
        Assertions.assertTrue(properties.containsKey(WSPluginPropertyManager.MTOM_ENABLED_PROPERTY));
        Assertions.assertTrue(properties.containsKey(WSPluginPropertyManager.PROP_LIST_PENDING_MESSAGES_MAXCOUNT));
        Assertions.assertTrue(properties.containsKey(WSPluginPropertyManager.PUSH_RULES));
        Assertions.assertTrue(properties.containsKey(WSPluginPropertyManager.PUSH_RULE_ENDPOINT_TEMPLATE));
        Assertions.assertEquals(DomibusPropertyMetadataDTO.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN,
                properties.get(WSPluginPropertyManager.PUSH_RULES).getComposableChildrenPattern());
        Assertions.assertFalse(properties.containsKey("unknown.property"));
    }
}
