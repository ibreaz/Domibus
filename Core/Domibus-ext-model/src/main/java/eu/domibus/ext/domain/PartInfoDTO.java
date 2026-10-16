package eu.domibus.ext.domain;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.springframework.util.MimeTypeUtils;

import jakarta.activation.DataHandler;
import java.io.Serializable;
import java.util.Objects;
import java.util.Set;

/**
 * DTO class for Part Info details
 *
 * It stores information about Part Info
 *
 * @author Tiago Miguel
 * @since 3.3
 */
public class PartInfoDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private static final String COMPRESSION_TYPE_PROPERTY = "CompressionType";

    private static final String COMPRESSION_TYPE_GZIP = "application/gzip";

    private static final String MIME_TYPE_PROPERTY = "MimeType";

    /**
     * Schema information  {@link SchemaDTO}
     */
    private SchemaDTO schema;

    /**
     * Description information {@link DescriptionDTO}
     */
    private DescriptionDTO description;

    /**
     * Part Properties details {@link PartPropertiesDTO}
     */
    private PartPropertiesDTO partProperties;

    /**
     * HRef link {@link String}
     */
    private String href;

    /**
     * InBody information
     */
    private boolean inBody;

    /**
     * MIME {@link String}
     */
    private String mime;

    /**
     * Payload length in bytes
     */
    private long length = -1;

    private DataHandler payloadDatahandler;

    public DataHandler getPayloadDatahandler() {
        return payloadDatahandler;
    }

    public void setPayloadDatahandler(DataHandler payloadDatahandler) {
        this.payloadDatahandler = payloadDatahandler;
    }

    /**
     * Gets the Schema information
     * @return Schema information {@link SchemaDTO}
     */
    public SchemaDTO getSchema() {
        return schema;
    }

    /**
     * Sets the Schema information
     * @param schema Schema information {@link SchemaDTO}
     */
    public void setSchema(SchemaDTO schema) {
        this.schema = schema;
    }

    /**
     * Gets Description information
     * @return Description information {@link DescriptionDTO}
     */
    public DescriptionDTO getDescription() {
        return description;
    }

    /**
     * Sets Description information
     * @param description Description information {@link DescriptionDTO}
     */
    public void setDescription(DescriptionDTO description) {
        this.description = description;
    }

    /**
     * Gets Part Properties details
     * @return Part Properties details {@link PartPropertiesDTO}
     */
    public PartPropertiesDTO getPartProperties() {
        return partProperties;
    }

    /**
     * Sets Part Properties details
     * @param partProperties Part Properties details {@link PartPropertiesDTO}
     */
    public void setPartProperties(PartPropertiesDTO partProperties) {
        this.partProperties = partProperties;
    }

    /**
     * Gets HRef link
     * @return HRef link {@link String}
     */
    public String getHref() {
        return href;
    }

    /**
     * Sets HRef link
     * @param href HRef link {@link String}
     */
    public void setHref(String href) {
        this.href = href;
    }

    /**
     * Gets InBody information
     * @return InBody information
     */
    public boolean getInBody() {
        return inBody;
    }

    /**
     * Sets InBody information
     * @param inBody InBody information
     */
    public void setInBody(boolean inBody) {
        this.inBody = inBody;
    }

    /**
     * Gets MIME
     * @return MIME {@link String}
     */
    public String getMime() {
        return mime;
    }

    /**
     * Sets MIME
     * @param mime MIME {@link String}
     */
    public void setMime(String mime) {
        this.mime = mime;
    }

    /**
     * Gets payload length in bytes
     * @return Payload length in bytes, or -1 if unknown
     */
    public long getLength() {
        return length;
    }

    /**
     * Sets payload length in bytes
     * @param length Payload length in bytes
     */
    public void setLength(long length) {
        this.length = length;
    }

    /**
     * Returns true if the payload has the CompressionType property, i.e. it is gzip on the wire.
     * The payload datahandler then holds the gzip content; the original MIME type is in the MimeType property.
     * The property name and value are the ones of MessageConstants.COMPRESSION_PROPERTY_KEY and COMPRESSION_PROPERTY_VALUE.
     */
    public boolean hasCompressionTypeProperty() {
        return propertiesOrEmpty().stream()
                .filter(Objects::nonNull)
                .anyMatch(this::isGzipCompressionTypeProperty);
    }

    /**
     * Returns the MIME type of the payload content in clear: the MimeType property if the payload is gzip on the wire,
     * otherwise the mime field. Not named as a getter, so that it is not serialized with the DTO.
     */
    public String resolveClearMimeType() {
        if (!hasCompressionTypeProperty()) {
            return mime;
        }
        final String mimeTypeProperty = findMimeTypeProperty();
        if (StringUtils.isBlank(mimeTypeProperty)) {
            return MimeTypeUtils.APPLICATION_OCTET_STREAM_VALUE;
        }
        return mimeTypeProperty;
    }

    private boolean isGzipCompressionTypeProperty(PropertyDTO property) {
        return Strings.CI.equals(property.getName(), COMPRESSION_TYPE_PROPERTY)
                && Strings.CI.equals(property.getValue(), COMPRESSION_TYPE_GZIP);
    }

    private String findMimeTypeProperty() {
        return propertiesOrEmpty().stream()
                .filter(Objects::nonNull)
                .filter(property -> Strings.CI.equals(property.getName(), MIME_TYPE_PROPERTY))
                .findFirst()
                .map(PropertyDTO::getValue)
                .orElse(null);
    }

    private Set<PropertyDTO> propertiesOrEmpty() {
        if (partProperties == null || partProperties.getProperty() == null) {
            return Set.of();
        }
        return partProperties.getProperty();
    }

    @Override
    public String toString() {
        return new ToStringBuilder(this)
                .append("schema", schema)
                .append("description", description)
                .append("partProperties", partProperties)
                .append("href", href)
                .append("inBody", inBody)
                .append("mime", mime)
                .append("length", length)
                .toString();
    }
}
