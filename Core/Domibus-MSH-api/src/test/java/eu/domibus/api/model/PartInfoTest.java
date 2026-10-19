package eu.domibus.api.model;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link PartInfo#hasCompressionTypeProperty()}, {@link PartInfo#getMimeProperty()},
 * {@link PartInfo#resolveClearMimeType()} and {@link PartInfo#resolveWireMimeType()}.
 *
 * @author maierga
 * @since 6.0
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

    @Test
    void getMimeProperty_returnsNull_whenPartPropertiesIsNull() {
        // given
        PartInfo partInfo = new PartInfo();
        partInfo.setPartProperties(null);

        // when
        String result = partInfo.getMimeProperty();

        // then
        assertNull(result);
    }

    @Test
    void getMimeProperty_returnsNull_whenMimeTypeIsMissing() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/gzip")));

        // when
        String result = partInfo.getMimeProperty();

        // then
        assertNull(result);
    }

    @Test
    void getMimeProperty_returnsValue_whenMimeTypeIsPresent() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/gzip"), partProperty("MimeType", "text/xml")));

        // when
        String result = partInfo.getMimeProperty();

        // then
        assertEquals("text/xml", result);
    }

    @Test
    void getMimeProperty_returnsValue_whenNameHasOtherCase() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("mimetype", "text/xml")));

        // when
        String result = partInfo.getMimeProperty();

        // then
        assertEquals("text/xml", result);
    }

    @Test
    void resolveClearMimeType_returnsMime_whenPayloadIsNotCompressed() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("MimeType", "text/plain")));
        partInfo.setMime("text/xml");

        // when
        String result = partInfo.resolveClearMimeType();

        // then
        assertEquals("text/xml", result);
    }

    @Test
    void resolveClearMimeType_returnsMimeTypeProperty_whenPayloadIsCompressed() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/gzip"), partProperty("MimeType", "text/xml")));
        partInfo.setMime("application/gzip");

        // when
        String result = partInfo.resolveClearMimeType();

        // then
        assertEquals("text/xml", result);
    }

    @Test
    void resolveClearMimeType_returnsOctetStream_whenCompressedWithoutMimeTypeProperty() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/gzip")));
        partInfo.setMime("application/gzip");

        // when
        String result = partInfo.resolveClearMimeType();

        // then
        assertEquals("application/octet-stream", result);
    }

    @Test
    void resolveClearMimeType_returnsOctetStream_whenCompressedWithBlankMimeTypeProperty() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/gzip"), partProperty("MimeType", " ")));
        partInfo.setMime("application/gzip");

        // when
        String result = partInfo.resolveClearMimeType();

        // then
        assertEquals("application/octet-stream", result);
    }

    @Test
    void resolveWireMimeType_returnsMime_whenPayloadIsNotCompressed() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("MimeType", "text/plain")));
        partInfo.setMime("text/xml");

        // when
        String result = partInfo.resolveWireMimeType();

        // then
        assertEquals("text/xml", result);
    }

    @Test
    void resolveWireMimeType_returnsGzip_whenPayloadIsCompressedWithOriginalMime() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/gzip"), partProperty("MimeType", "text/xml")));
        partInfo.setMime("text/xml");

        // when
        String result = partInfo.resolveWireMimeType();

        // then
        assertEquals("application/gzip", result);
    }

    @Test
    void resolveWireMimeType_returnsGzip_whenPayloadIsCompressedWithGzipMime() {
        // given
        PartInfo partInfo = partInfoWith(propertiesOf(partProperty("CompressionType", "application/gzip"), partProperty("MimeType", "text/xml")));
        partInfo.setMime("application/gzip");

        // when
        String result = partInfo.resolveWireMimeType();

        // then
        assertEquals("application/gzip", result);
    }

    @Test
    void resolveWireMimeType_returnsMime_whenPartPropertiesIsNull() {
        // given
        PartInfo partInfo = partInfoWith(null);
        partInfo.setMime("text/xml");

        // when
        String result = partInfo.resolveWireMimeType();

        // then
        assertEquals("text/xml", result);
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
