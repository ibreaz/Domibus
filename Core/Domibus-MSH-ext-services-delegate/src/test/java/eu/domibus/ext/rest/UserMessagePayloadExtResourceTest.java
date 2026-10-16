package eu.domibus.ext.rest;

import eu.domibus.ext.domain.PartInfoDTO;
import eu.domibus.ext.domain.PartPropertiesDTO;
import eu.domibus.ext.domain.PropertyDTO;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.services.PayloadExtService;
import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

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

class UserMessagePayloadExtResourceTest {

    private static final long MESSAGE_ENTITY_ID = 1L;
    private static final String CID = "cid:message";
    private static final String XML_MIME_TYPE = "text/xml";
    private static final String GZIP_MIME_TYPE = "application/gzip";
    private static final byte[] XML_PAYLOAD = "<hello>world</hello>".getBytes(StandardCharsets.UTF_8);

    private PayloadExtService payloadExtService;

    private UserMessagePayloadExtResource userMessagePayloadExtResource;

    @BeforeEach
    void setUp() {
        payloadExtService = Mockito.mock(PayloadExtService.class);
        userMessagePayloadExtResource = new UserMessagePayloadExtResource(payloadExtService, Mockito.mock(ExtExceptionHelper.class));
    }

    @Test
    void getPayloadMediaType_whenPayloadIsCompressed_returnsMimeTypeProperty() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(GZIP_MIME_TYPE, property("CompressionType", GZIP_MIME_TYPE), property("MimeType", XML_MIME_TYPE));

        // when
        MediaType result = userMessagePayloadExtResource.getPayloadMediaType(partInfo);

        // then
        assertEquals(MediaType.TEXT_XML, result);
    }

    @Test
    void getPayloadMediaType_whenPayloadIsNotCompressed_returnsMime() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(XML_MIME_TYPE, property("MimeType", "application/pdf"));

        // when
        MediaType result = userMessagePayloadExtResource.getPayloadMediaType(partInfo);

        // then
        assertEquals(MediaType.TEXT_XML, result);
    }

    @Test
    void getPayloadMediaType_whenPayloadIsCompressedWithoutMimeTypeProperty_returnsOctetStream() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(GZIP_MIME_TYPE, property("CompressionType", GZIP_MIME_TYPE));

        // when
        MediaType result = userMessagePayloadExtResource.getPayloadMediaType(partInfo);

        // then
        assertEquals(MediaType.APPLICATION_OCTET_STREAM, result);
    }

    @Test
    void downloadPayloadByEntityId_whenPayloadIsCompressed_writesDecompressedPayloadWithOriginalContentType() throws IOException {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(GZIP_MIME_TYPE, property("CompressionType", GZIP_MIME_TYPE), property("MimeType", XML_MIME_TYPE));
        partInfo.setPayloadDatahandler(new DataHandler(new BytesDataSource(gzip(XML_PAYLOAD), GZIP_MIME_TYPE)));
        Mockito.when(payloadExtService.getPayload(MESSAGE_ENTITY_ID, CID)).thenReturn(partInfo);
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        userMessagePayloadExtResource.downloadPayloadByEntityId(MESSAGE_ENTITY_ID, CID, response);

        // then
        assertEquals(XML_MIME_TYPE, response.getContentType());
        assertArrayEquals(XML_PAYLOAD, response.getContentAsByteArray());
    }

    @Test
    void downloadPayloadByEntityId_whenPayloadIsNotCompressed_writesPayloadAsStored() {
        // given
        PartInfoDTO partInfo = partInfoWithProperties(XML_MIME_TYPE, property("MimeType", XML_MIME_TYPE));
        partInfo.setPayloadDatahandler(new DataHandler(new BytesDataSource(XML_PAYLOAD, XML_MIME_TYPE)));
        Mockito.when(payloadExtService.getPayload(MESSAGE_ENTITY_ID, CID)).thenReturn(partInfo);
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        userMessagePayloadExtResource.downloadPayloadByEntityId(MESSAGE_ENTITY_ID, CID, response);

        // then
        assertEquals(XML_MIME_TYPE, response.getContentType());
        assertArrayEquals(XML_PAYLOAD, response.getContentAsByteArray());
    }

    private PartInfoDTO partInfoWithProperties(String mime, PropertyDTO... properties) {
        PartPropertiesDTO partProperties = new PartPropertiesDTO();
        partProperties.setProperty(new HashSet<>(Set.of(properties)));
        PartInfoDTO partInfo = new PartInfoDTO();
        partInfo.setHref(CID);
        partInfo.setMime(mime);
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
