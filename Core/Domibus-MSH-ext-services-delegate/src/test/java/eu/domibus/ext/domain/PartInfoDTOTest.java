package eu.domibus.ext.domain;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartInfoDTOTest {

    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";

    @Test
    void hasCompressionTypeProperty_whenNoPartProperties_returnsFalse() {
        // given
        PartInfoDTO partInfo = new PartInfoDTO();

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_whenPropertySetIsNull_returnsFalse() {
        // given
        PartInfoDTO partInfo = new PartInfoDTO();
        partInfo.setPartProperties(new PartPropertiesDTO());

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_whenCompressionTypeHasOtherValue_returnsFalse() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("CompressionType", "application/zip"));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_whenOnlyMimeTypeIsPresent_returnsFalse() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("MimeType", XML_MIME_TYPE));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertFalse(result);
    }

    @Test
    void hasCompressionTypeProperty_whenGzipCompressionTypeIsPresent_returnsTrue() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("CompressionType", GZIP_MIME_TYPE));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertTrue(result);
    }

    @Test
    void hasCompressionTypeProperty_whenNameAndValueHaveOtherCase_returnsTrue() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("compressiontype", "APPLICATION/GZIP"));

        // when
        boolean result = partInfo.hasCompressionTypeProperty();

        // then
        assertTrue(result);
    }

    @Test
    void resolveClearMimeType_whenPayloadIsNotCompressed_returnsMime() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("MimeType", "application/pdf"));
        partInfo.setMime(XML_MIME_TYPE);

        // when
        String result = partInfo.resolveClearMimeType();

        // then
        assertEquals(XML_MIME_TYPE, result);
    }

    @Test
    void resolveClearMimeType_whenPayloadIsCompressed_returnsMimeTypeProperty() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("CompressionType", GZIP_MIME_TYPE), property("mimetype", XML_MIME_TYPE));
        partInfo.setMime(GZIP_MIME_TYPE);

        // when
        String result = partInfo.resolveClearMimeType();

        // then
        assertEquals(XML_MIME_TYPE, result);
    }

    @Test
    void resolveClearMimeType_whenPayloadIsCompressedWithoutMimeTypeProperty_returnsOctetStream() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("CompressionType", GZIP_MIME_TYPE));
        partInfo.setMime(GZIP_MIME_TYPE);

        // when
        String result = partInfo.resolveClearMimeType();

        // then
        assertEquals("application/octet-stream", result);
    }

    private PartInfoDTO partInfoWithProperties(PropertyDTO... properties) {
        PartPropertiesDTO partProperties = new PartPropertiesDTO();
        partProperties.setProperty(new HashSet<>(Set.of(properties)));
        PartInfoDTO partInfo = new PartInfoDTO();
        partInfo.setPartProperties(partProperties);
        return partInfo;
    }

    private PropertyDTO property(String name, String value) {
        PropertyDTO property = new PropertyDTO();
        property.setName(name);
        property.setValue(value);
        return property;
    }
}
