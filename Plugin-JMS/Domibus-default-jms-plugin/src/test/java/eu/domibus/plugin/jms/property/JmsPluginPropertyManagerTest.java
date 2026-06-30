package eu.domibus.plugin.jms.property;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.ext.exceptions.DomibusPropertyExtException;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import eu.domibus.ext.services.DomainExtService;
import eu.domibus.ext.services.DomibusConfigurationExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Map;

import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_DOMAIN_ENABLED;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_OUT_ROUTING;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_PRODUCER_NOTIFICATION_ERROR_ROUTING;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_REPLY_ROUTING;
import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class JmsPluginPropertyManagerTest {

    @InjectMocks
    JmsPluginPropertyManager jmsPluginPropertyManager;

    @Mock
    protected DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    protected DomainExtService domainExtService;

    @Mock
    DomibusConfigurationExtService domibusConfigurationExtService;

    @Spy
    ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    private final String jmsProperty = "jmsplugin.fromPartyId";
    private final String testValue = "new-value";
    private final DomainDTO testDomain = new DomainDTO("default", "default");

    @Test
    public void setKnownPropertyValue() {

        when(domibusPropertyExtService.getProperty(jmsProperty)).thenReturn("old-value", testValue);

        final String oldValue = jmsPluginPropertyManager.getKnownPropertyValue(jmsProperty);
        jmsPluginPropertyManager.setKnownPropertyValue(jmsProperty, testValue);
        final String newValue = jmsPluginPropertyManager.getKnownPropertyValue(jmsProperty);

        Assertions.assertTrue(oldValue != newValue);
        Assertions.assertEquals(testValue, newValue);
    }

    @Test
    public void getKnownProperties() {
        Map<String, DomibusPropertyMetadataDTO> properties = jmsPluginPropertyManager.getKnownProperties();
        Assertions.assertTrue(properties.containsKey(jmsProperty));
        Assertions.assertTrue(properties.containsKey(JMSPLUGIN_QUEUE_OUT_ROUTING));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_OUT_ROUTING_SERVICE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_OUT_ROUTING_ACTION_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_OUT_ROUTING_QUEUE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JMSPLUGIN_QUEUE_REPLY_ROUTING));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_REPLY_ROUTING_SERVICE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_REPLY_ROUTING_ACTION_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_REPLY_ROUTING_QUEUE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING_SERVICE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING_ACTION_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING_QUEUE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JMSPLUGIN_QUEUE_PRODUCER_NOTIFICATION_ERROR_ROUTING));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_PRODUCER_NOTIFICATION_ERROR_ROUTING_SERVICE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_PRODUCER_NOTIFICATION_ERROR_ROUTING_ACTION_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.JMSPLUGIN_QUEUE_PRODUCER_NOTIFICATION_ERROR_ROUTING_QUEUE_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.SUBMISSION_PROCESSING_TYPE_RULES_PROPERTY));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.SUBMISSION_PROCESSING_TYPE_RULE_MPC_PATTERN_TEMPLATE));
        Assertions.assertTrue(properties.containsKey(JmsPluginPropertyManager.SUBMISSION_PROCESSING_TYPE_RULE_PROCESSING_TYPE_TEMPLATE));
        Assertions.assertEquals(DomibusPropertyMetadataDTO.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN,
                properties.get(JMSPLUGIN_QUEUE_OUT_ROUTING).getComposableChildrenPattern());
        Assertions.assertEquals(DomibusPropertyMetadataDTO.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN,
                properties.get(JMSPLUGIN_QUEUE_REPLY_ROUTING).getComposableChildrenPattern());
        Assertions.assertEquals(DomibusPropertyMetadataDTO.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN,
                properties.get(JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING).getComposableChildrenPattern());
        Assertions.assertEquals(DomibusPropertyMetadataDTO.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN,
                properties.get(JMSPLUGIN_QUEUE_PRODUCER_NOTIFICATION_ERROR_ROUTING).getComposableChildrenPattern());
        Assertions.assertEquals(DomibusPropertyMetadataDTO.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN,
                properties.get(JmsPluginPropertyManager.SUBMISSION_PROCESSING_TYPE_RULES_PROPERTY).getComposableChildrenPattern());
        Assertions.assertTrue(properties.get(JmsPluginPropertyManager.SUBMISSION_PROCESSING_TYPE_RULES_PROPERTY).isWritable());
    }

    @Test
    public void hasKnownProperty() {
        boolean hasProperty = jmsPluginPropertyManager.hasKnownProperty(jmsProperty);
        Assertions.assertTrue(hasProperty);
    }

    @Test
    public void testUnknownProperty() {
        String unknownPropertyName = "jmsplugin.unknown.property";

        String value = jmsPluginPropertyManager.getKnownPropertyValue(unknownPropertyName);
        Assertions.assertTrue(StringUtils.isBlank(value));
    }

}
