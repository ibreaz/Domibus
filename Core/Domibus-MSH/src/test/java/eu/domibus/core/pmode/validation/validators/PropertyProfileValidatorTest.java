package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.model.Messaging;
import eu.domibus.api.model.UserMessage;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Property;
import eu.domibus.common.model.configuration.PropertySet;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 4.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PropertyProfileValidatorTest {

    @InjectMocks
    PropertyProfileValidator propertyProfileValidator;

    @Test
    public void validateTest(@Mock UserMessage userMessage,
            @Mock eu.domibus.api.model.MessageProperty property1,
            @Mock eu.domibus.api.model.MessageProperty property2,
            @Mock LegConfiguration legConfiguration,
            @Mock PropertySet propertySet) throws EbMS3Exception {
        Set<eu.domibus.api.model.MessageProperty> messageProperties = new HashSet<>();
        messageProperties.add(property1);
        messageProperties.add(property2);

        Set<eu.domibus.common.model.configuration.Property> properties = new HashSet<>();
        properties.add(createProperty(MessageConstants.ORIGINAL_SENDER));
        properties.add(createProperty(MessageConstants.FINAL_RECIPIENT));
        when(property1.getName()).thenReturn(MessageConstants.ORIGINAL_SENDER);
        when(property2.getName()).thenReturn(MessageConstants.FINAL_RECIPIENT);
        when(legConfiguration.getPropertySet()).thenReturn(propertySet);
        when(propertySet.getProperties()).thenReturn(properties);
        when(userMessage.getMessageProperties()).thenReturn(messageProperties);

        propertyProfileValidator.validate(userMessage, legConfiguration);
    }

    @Test
    public void validateWithMissingUserMessageProperties(@Mock UserMessage userMessage,
            @Mock eu.domibus.api.model.MessageProperty property1,
            @Mock eu.domibus.api.model.MessageProperty property2,
            @Mock LegConfiguration legConfiguration,
            @Mock PropertySet propertySet) throws EbMS3Exception {

        Set<eu.domibus.common.model.configuration.Property> properties = new HashSet<>();
        properties.add(createProperty(MessageConstants.ORIGINAL_SENDER));
        properties.add(createProperty(MessageConstants.FINAL_RECIPIENT));
        when(legConfiguration.getPropertySet()).thenReturn(propertySet);
        when(propertySet.getProperties()).thenReturn(properties);
        when(userMessage.getMessageProperties()).thenReturn(null);

        propertyProfileValidator.validate(userMessage, legConfiguration);
    }


    @Test
    public void validateMissingPropertyTest(@Mock UserMessage userMessage,
            @Mock LegConfiguration legConfiguration,
            @Mock PropertySet propertySet) throws EbMS3Exception {

        when(legConfiguration.getPropertySet()).thenReturn(propertySet);

        propertyProfileValidator.validate(userMessage, legConfiguration);
    }

    @Test
    public void validateRejectsAutoSendPropertyWhenNotProfiled(@Injectable UserMessage userMessage,
                                                                @Injectable eu.domibus.api.model.MessageProperty autoSendProperty,
                                                                @Injectable LegConfiguration legConfiguration,
                                                                @Injectable PropertySet propertySet) {
        Set<eu.domibus.api.model.MessageProperty> messageProperties = new HashSet<>();
        messageProperties.add(autoSendProperty);

        Set<eu.domibus.common.model.configuration.Property> properties = new HashSet<>();
        properties.add(createProperty(MessageConstants.ORIGINAL_SENDER));

        new Expectations() {{
            autoSendProperty.getName();
            result = "autoSendIfComplete";

            legConfiguration.getPropertySet();
            result = propertySet;

            propertySet.getProperties();
            result = properties;

            userMessage.getMessageProperties();
            result = messageProperties;
        }};

        EbMS3Exception e = Assertions.assertThrows(EbMS3Exception.class,
            () -> propertyProfileValidator.validate(userMessage, legConfiguration));
        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, e.getEbMS3ErrorCode());
        Assertions.assertEquals("Property profiling for this exchange does not include a property named [autoSendIfComplete]", e.getMessage());
    }


    @Test
    public void checkDuplicateMessagePropertiesTest(@Mock Messaging messaging,
            @Mock Property profiledProperty,
            @Mock eu.domibus.api.model.MessageProperty messageProperty,
            @Mock eu.domibus.api.model.MessageProperty messageProperty1) {
        Set<Property> properties = new HashSet<>();
        properties.add(createProperty(MessageConstants.ORIGINAL_SENDER));
        String duplicateMessageProperty = "originalSender";
        Set<eu.domibus.api.model.MessageProperty> messagePropertiesSet = new HashSet<>();
        messagePropertiesSet.add(messageProperty);
        messagePropertiesSet.add(messageProperty1);
        final List<Property> modifiablePropertyList = new ArrayList<>(properties);
        when(messageProperty.getName()).thenReturn(duplicateMessageProperty);
        when(messageProperty1.getName()).thenReturn(duplicateMessageProperty);

        try {
            propertyProfileValidator.checkDuplicateMessageProperties(modifiablePropertyList, messagePropertiesSet);
            Assertions.fail();
        } catch (EbMS3Exception e) {
            Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0052, e.getEbMS3ErrorCode());
            Assertions.assertEquals("Duplicate Message property found for property name [originalSender]", e.getMessage());
        }

    }

    private Property createProperty(String name) {
        Property property = new Property();
        property.setName(name);
        property.setRequired(false);
        property.setKey(name);
        property.setDatatype("String");
        return property;
    }
}
