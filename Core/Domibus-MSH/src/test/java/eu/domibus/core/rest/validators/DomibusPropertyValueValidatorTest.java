package eu.domibus.core.rest.validators;

import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.validators.DomibusPropertyValidator;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_VALIDATION_ENABLED;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusPropertyValueValidatorTest {

    @Spy
    @InjectMocks
    DomibusPropertyValueValidator domibusPropertyValueValidator;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    FieldBlacklistValidator fieldBlacklistValidator;

    @Test
    public void shouldUseBlacklistValidatorForStrings(@Mock DomibusProperty property, @Mock DomibusPropertyMetadata metadata) {

        when(property.getMetadata()).thenReturn(metadata);
        doReturn(null).when(domibusPropertyValueValidator).getValidator(any());
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROPERTY_VALIDATION_ENABLED)).thenReturn(true);

        domibusPropertyValueValidator.validate(property);
        verify(fieldBlacklistValidator).validateWithEmptyWhitelist(property.getValue());
    }

    @Test
    public void shouldUsePropertyValueValidatorWhenAvailable(@Mock DomibusProperty property, @Mock DomibusPropertyMetadata metadata, @Mock DomibusPropertyValidator validator) {

        when(property.getMetadata()).thenReturn(metadata);
        doReturn(validator).when(domibusPropertyValueValidator).getValidator(any());
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROPERTY_VALIDATION_ENABLED)).thenReturn(true);
        when(validator.isValid(property.getValue())).thenReturn(true);

        domibusPropertyValueValidator.validate(property);
        verify(fieldBlacklistValidator, never()).validateWithEmptyWhitelist(property.getValue());
    }

    @Test
    public void shouldNotPerformValidationIfDisabled(@Mock DomibusProperty property) {

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PROPERTY_VALIDATION_ENABLED)).thenReturn(false);

        domibusPropertyValueValidator.validate(property);
    }

    @Test
    public void testValidatorOfUnknownPropertyType() {
        DomibusPropertyMetadata propertyMetadata = new DomibusPropertyMetadata();
        propertyMetadata.setType("UNKNOWN_TYPE");

        DomibusPropertyValidator validator = domibusPropertyValueValidator.getValidator(propertyMetadata);
        Assertions.assertNull(validator);
    }

    @Test
    public void testValidatorOfKnownPropertyType() {
        DomibusPropertyMetadata propertyMetadata = new DomibusPropertyMetadata();
        propertyMetadata.setType(String.valueOf(DomibusPropertyMetadata.Type.CONCURRENCY));

        DomibusPropertyValidator validator = domibusPropertyValueValidator.getValidator(propertyMetadata);
        Assertions.assertNotNull(validator);
    }

}
