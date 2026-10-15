package eu.domibus.api.model;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link PartInfo#hasCompressionTypeProperty()}.
 *
 * @author maierga
 * @since 5.2.2
 */
class PartInfoTest {

    @Test
    void hasCompressionTypeProperty_returnsFalse_whenPartPropertiesIsNull() {
        // given
        PartInfo partInfo = new PartInfo();
        partInfo.setPartProperties(null);

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_returnsFalse_whenPartPropertiesIsEmpty() {
        // given
        PartInfo partInfo = partInfoWith(new HashSet<>());

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_returnsFalse_whenOnlyOtherPropertiesArePresent() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("MimeType", "text/xml")));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_returnsFalse_whenCompressionTypeHasOtherValue() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/zip")));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_returnsFalse_whenCompressionTypeHasNoValue() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", null)));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_returnsTrue_whenCompressionTypeIsGzip() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(
                partProperty("MimeType", "text/xml"),
                partProperty("CompressionType", "application/gzip")));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertTrue(result);
    }

    @Test
    void hasCompressionTypeProperty_returnsTrue_whenNameAndValueHaveOtherCase() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("compressiontype", "APPLICATION/GZIP")));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertTrue(result);
    }

    private PartInfo partInfoWith(Set<PartProperty> partProperties) {
        PartInfo partInfo = new PartInfo();
        partInfo.setPartProperties(partProperties);
        return partInfo;
    }

    private Set<PartProperty> propertiesOf(PartProperty... partProperties) {
        Set<PartProperty> result = new HashSet<>();
        for (PartProperty partProperty : partProperties) {
            result.add(partProperty);
        }
        return result;
    }

    private PartProperty partProperty(String name, String value) {
        PartProperty partProperty = new PartProperty();
        partProperty.setName(name);
        partProperty.setValue(value);
        return partProperty;
    }
}
