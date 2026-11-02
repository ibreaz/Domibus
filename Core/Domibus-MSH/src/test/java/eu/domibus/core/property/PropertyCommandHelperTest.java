package eu.domibus.core.property;

import eu.domibus.api.property.DomibusPropertyMetadata;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PropertyCommandHelperTest {

    @Mock
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @InjectMocks
    private PropertyCommandHelper propertyCommandHelper;

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"plain-secret", "ENC(encrypted-secret)"})
    void masksPasswordValues(String value) {
        String propertyName = "password.property";
        DomibusPropertyMetadata metadata = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);
        metadata.setType(DomibusPropertyMetadata.Type.PASSWORD.name());
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(metadata);

        assertEquals("******", propertyCommandHelper.getPropertyValueForLog(propertyName, value));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"value with spaces"})
    void preservesNonPasswordValues(String value) {
        String propertyName = "string.property";
        DomibusPropertyMetadata metadata = new DomibusPropertyMetadata(propertyName, DomibusPropertyMetadata.Usage.DOMAIN, true);
        metadata.setType(DomibusPropertyMetadata.Type.STRING.name());
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(metadata);

        assertEquals(value, propertyCommandHelper.getPropertyValueForLog(propertyName, value));
    }
}
