package eu.domibus.ext.delegate.services.message;

import eu.domibus.core.spi.validation.UserMessageValidatorSpi;
import eu.domibus.ext.delegate.mapper.DomibusExtMapper;
import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.domain.PartPropertiesDTO;
import eu.domibus.ext.domain.PropertyDTO;
import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class UserMessageValidatorServiceDelegateImplTest {

    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final byte[] XML_PAYLOAD = "<hello>world</hello>".getBytes(StandardCharsets.UTF_8);

    private UserMessageValidatorServiceDelegateImpl userMessageValidatorServiceDelegate;

    @BeforeEach
    void setUp() {
        userMessageValidatorServiceDelegate = new UserMessageValidatorServiceDelegateImpl(Mockito.mock(UserMessageValidatorSpi.class), Mockito.mock(DomibusExtMapper.class));
    }

    @Test
    void handleDecompression_whenPayloadIsCompressed_setsDecompressedDatahandlerWithMimeTypeProperty() throws IOException {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("CompressionType", GZIP_MIME_TYPE), property("MimeType", XML_MIME_TYPE));
        partInfo.setPayloadDatahandler(new DataHandler(new BytesDataSource(gzip(XML_PAYLOAD), GZIP_MIME_TYPE)));

        // when
        userMessageValidatorServiceDelegate.handleDecompression(partInfo);

        // then
        assertEquals(XML_MIME_TYPE, partInfo.getPayloadDatahandler().getContentType());
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo.getPayloadDatahandler()));
        assertEquals(GZIP_MIME_TYPE, partInfo.getMime());
    }

    @Test
    void handleDecompression_whenPayloadIsCompressedWithoutMimeTypeProperty_setsDecompressedDatahandlerWithOctetStream() throws IOException {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("CompressionType", GZIP_MIME_TYPE));
        partInfo.setPayloadDatahandler(new DataHandler(new BytesDataSource(gzip(XML_PAYLOAD), GZIP_MIME_TYPE)));

        // when
        userMessageValidatorServiceDelegate.handleDecompression(partInfo);

        // then
        assertEquals("application/octet-stream", partInfo.getPayloadDatahandler().getContentType());
        assertArrayEquals(XML_PAYLOAD, readContent(partInfo.getPayloadDatahandler()));
    }

    @Test
    void handleDecompression_whenPayloadIsNotCompressed_keepsDatahandler() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("MimeType", XML_MIME_TYPE));
        DataHandler dataHandler = new DataHandler(new BytesDataSource(XML_PAYLOAD, XML_MIME_TYPE));
        partInfo.setPayloadDatahandler(dataHandler);

        // when
        userMessageValidatorServiceDelegate.handleDecompression(partInfo);

        // then
        assertSame(dataHandler, partInfo.getPayloadDatahandler());
    }

    @Test
    void handleDecompression_whenCompressedPayloadHasNoContent_keepsMissingDatahandler() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(property("CompressionType", GZIP_MIME_TYPE), property("MimeType", XML_MIME_TYPE));

        // when
        userMessageValidatorServiceDelegate.handleDecompression(partInfo);

        // then
        assertNull(partInfo.getPayloadDatahandler());
    }

    private PartInfoDTO partInfoWithProperties(PropertyDTO... properties) {
        PartPropertiesDTO partProperties = new PartPropertiesDTO();
        partProperties.setProperty(new HashSet<>(Set.of(properties)));
        PartInfoDTO partInfo = new PartInfoDTO();
        partInfo.setHref("cid:message");
        partInfo.setMime(GZIP_MIME_TYPE);
        partInfo.setPartProperties(partProperties);
        return partInfo;
    }

    private PropertyDTO property(String name, String value) {
        PropertyDTO property = new PropertyDTO();
        property.setName(name);
        property.setValue(value);
        return property;
    }

    private byte[] gzip(byte[] content) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (GZIPOutputStream gzipOutputStream = new GZIPOutputStream(outputStream)) {
            gzipOutputStream.write(content);
        }
        return outputStream.toByteArray();
    }

    private byte[] readContent(DataHandler dataHandler) throws IOException {
        try (InputStream inputStream = dataHandler.getInputStream()) {
            return inputStream.readAllBytes();
        }
    }

    private record BytesDataSource(byte[] content, String contentType) implements DataSource {

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(content);
        }

        @Override
        public OutputStream getOutputStream() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getContentType() {
            return contentType;
        }

        @Override
        public String getName() {
            return "bytes";
        }
    }
}
