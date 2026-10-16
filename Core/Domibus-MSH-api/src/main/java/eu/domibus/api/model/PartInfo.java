package eu.domibus.api.model;

import eu.domibus.api.ebms3.model.Ebms3Property;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.springframework.util.MimeTypeUtils;

import jakarta.activation.DataHandler;
import jakarta.persistence.*;
import java.util.*;
import java.util.stream.Collectors;

import static eu.domibus.api.ebms3.model.Ebms3Property.*;
import static org.springframework.util.MimeTypeUtils.APPLICATION_OCTET_STREAM_VALUE;

/**
 * @author Cosmin Baciu
 * @since 5.0
 */
@NamedQueries({
        @NamedQuery(name = "PartInfo.findPartInfos", query = "select distinct pi from PartInfo pi left join fetch pi.partPropertyRefs where pi.userMessage.entityId=:ENTITY_ID order by pi.partOrder"),
        @NamedQuery(name = "PartInfo.findPartInfosByUserMessageEntityIds", query = "select distinct pi from PartInfo pi left join fetch pi.partPropertyRefs where pi.userMessage.entityId IN :ENTITY_IDS order by pi.userMessage.entityId, pi.partOrder"),
        @NamedQuery(name = "PartInfo.findPartInfoByUserMessageEntityIdAndCid", query = "select distinct pi from PartInfo pi left join fetch pi.partPropertyRefs where pi.userMessage.entityId=:ENTITY_ID and pi.href=:CID"),
        @NamedQuery(name = "PartInfo.findPartInfoByUserMessageIdAndCid", query = "select distinct pi from PartInfo pi left join fetch pi.partPropertyRefs where pi.userMessage.messageId=:MESSAGE_ID and pi.href=:CID"),
        @NamedQuery(name = "PartInfo.findFilenames", query = "select new eu.domibus.api.model.PartInfoDto(pi.entityId, pi.fileName, pi.payloadManagerSPI) from PartInfo pi where pi.userMessage.entityId IN :ENTITY_IDS and pi.fileName is not null"),
        @NamedQuery(name = "PartInfo.findPartInfo", query = "select new eu.domibus.api.model.PartInfoDto(pi.entityId, pi.fileName, pi.payloadManagerSPI) from PartInfo pi where pi.userMessage.entityId = :ENTITY_ID"),
        @NamedQuery(name = "PartInfo.emptyPayloads", query = "update PartInfo p set p.binaryData = null where p.entityId in :ENTITY_IDS"),
        @NamedQuery(name = "PartInfo.findPartInfosLength", query = "select pi.length from PartInfo pi where pi.userMessage.entityId=:ENTITY_ID"),
        @NamedQuery(name = "PartInfo.countMissingContentByUserMessageEntityId", query = "select count(pi) from PartInfo pi where pi.userMessage.entityId=:ENTITY_ID and pi.processingState in :MISSING_STATES"),
})
@Entity
@Table(name = "TB_PART_INFO")
public class PartInfo extends AbstractBaseEntity implements Comparable<PartInfo> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartInfo.class);

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "USER_MESSAGE_ID_FK")
    protected UserMessage userMessage;

    @OneToMany(cascade = CascadeType.PERSIST, fetch = FetchType.LAZY, mappedBy = "partInfo")
    private Set<PartPropertyRef> partPropertyRefs;

    @Transient
    private Set<PartProperty> partProperties; //NOSONAR

    @Embedded
    protected Description description; //NOSONAR

    @Column(name = "HREF")
    protected String href;

    @Column(name = "PAYLOAD_MANAGER_SPI")
    protected String payloadManagerSPI;

    @Lob
    @Column(name = "BINARY_DATA")
    @Basic(fetch = FetchType.EAGER)
    protected byte[] binaryData;

    @Column(name = "FILENAME")
    protected String fileName;

    @Column(name = "IN_BODY")
    protected boolean inBody;

    @Transient
    protected DataHandler payloadDatahandler; //NOSONAR

    @Column(name = "MIME")
    private String mime;

    @Column(name = "PART_LENGTH")
    protected long length = -1;

    @Column(name = "PART_ORDER")
    private int partOrder = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "TYPE", length = 50)
    private PayloadType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "PROCESSING_STATE", length = 50)
    private PayloadProcessingState processingState;

    @Column(name = "PROCESSING_DETAIL", length = 1024)
    private String processingDetail;

    @Column(name = "ENCRYPTED")
    protected Boolean encrypted;

    @Column(name = "COMPRESSED")
    protected Boolean compressed;

    @Transient
    protected Long maxSize;

    @Transient
    public String getMimeProperty() {
        if (CollectionUtils.isEmpty(partProperties)) {
            return null;
        }
        return partProperties.stream()
                .filter(Objects::nonNull)
                .filter(partProperty -> Strings.CI.equals(partProperty.getName(), MIME_TYPE))
                .findFirst()
                .map(Property::getValue)
                .orElse(null);
    }

    /**
     * Returns true if the payload is sent compressed (gzip) on the wire, i.e. it has the CompressionType property.
     * For payloads saved before the compressed flag was set on sent messages, this property is the only information.
     */
    @Transient
    public boolean hasCompressionTypeProperty() {
        if (CollectionUtils.isEmpty(partProperties)) {
            return false;
        }
        return partProperties.stream()
                .filter(Objects::nonNull)
                .anyMatch(this::isGzipCompressionTypeProperty);
    }

    /**
     * Returns the MIME type of the payload content in clear: the MimeType property if the payload is gzip on the wire,
     * otherwise the mime field. A payload gzip on the wire without MimeType property gets application/octet-stream.
     */
    @Transient
    public String resolveClearMimeType() {
        if (!hasCompressionTypeProperty()) {
            return mime;
        }
        final String mimeTypeProperty = getMimeProperty();
        if (StringUtils.isBlank(mimeTypeProperty)) {
            LOG.debug("Payload [{}] is sent compressed without MimeType property, using [{}]", href, APPLICATION_OCTET_STREAM_VALUE);
            return APPLICATION_OCTET_STREAM_VALUE;
        }
        return mimeTypeProperty;
    }

    /**
     * Returns the MIME type of the payload as sent on the wire: application/gzip if the payload is gzip on the wire,
     * otherwise the mime field. It is the type of the payload data handler and of the attachment.
     */
    @Transient
    public String resolveWireMimeType() {
        if (hasCompressionTypeProperty()) {
            return COMPRESSION_TYPE_GZIP;
        }
        return mime;
    }

    private boolean isGzipCompressionTypeProperty(Property partProperty) {
        return Strings.CI.equals(partProperty.getName(), COMPRESSION_TYPE)
                && Strings.CI.equals(partProperty.getValue(), COMPRESSION_TYPE_GZIP);
    }

    /**
     * Returns the payload as stored, decrypted: gzip, as sent on the wire, if the CompressionType property is present,
     * whatever the compressed flag; the original content for a payload received compressed.
     * Use {@link PartInfoService#getClearPayloadInputStream(PartInfo)} to read the content in clear.
     */
    @Transient
    public DataHandler getPayloadDatahandler() {
        return payloadDatahandler;
    }

    @Transient
    public void setPayloadDatahandler(final DataHandler payloadDatahandler) {
        this.payloadDatahandler = payloadDatahandler;
    }

    public byte[] getBinaryData() {
        return binaryData;
    }

    public void setBinaryData(byte[] binaryData) {
        this.binaryData = binaryData;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getMime() {
        return mime;
    }

    public void setMime(final String mime) {
        this.mime = mime;
    }

    public boolean isInBody() {
        return this.inBody;
    }

    public void setInBody(final boolean inBody) {
        this.inBody = inBody;
    }

    public String getFileName() {
        return fileName;
    }

    public boolean isEncrypted() {
        return BooleanUtils.toBoolean(encrypted);
    }

    public void setEncrypted(boolean encrypted) {
        this.encrypted = encrypted;
    }

    public Boolean getCompressed() {
        return BooleanUtils.toBoolean(compressed);
    }

    public void setCompressed(Boolean compressed) {
        this.compressed = compressed;
    }

    public UserMessage getUserMessage() {
        return userMessage;
    }

    public void setUserMessage(UserMessage userMessage) {
        this.userMessage = userMessage;
    }

    @Transient
    public Set<PartPropertyRef> getPartPropertyRefs() {
        return partPropertyRefs;
    }

    @Transient
    public void setPartPropertyRefs(Set<PartPropertyRef> partPropertyRefs) {
        this.partPropertyRefs = partPropertyRefs;
    }

    @Transient
    public Set<PartProperty> getPartProperties() {
        return partProperties;
    }

    @Transient
    public void setPartProperties(Set<PartProperty> partProperties) {
        this.partProperties = partProperties;

        if (propertiesExist(partProperties)) {
            LOG.debug("partProperties already set");
            return;
        }

        this.partPropertyRefs = new HashSet<>();
        if (CollectionUtils.isEmpty(partProperties)) {
            LOG.debug("partProperties is empty");
            return;
        }

        partProperties.forEach(this::doAddPropertyRef);
    }

    @Transient
    public void addProperty(PartProperty partProperty) {
        if (partProperty == null) {
            LOG.debug("partProperty is null");
            return;
        }

        if (!propertyExists(partProperty)) {
            if (this.partProperties == null) {
                this.partProperties = new HashSet<>();
            }
            this.partProperties.add(partProperty);
        } else {
            LOG.debug("partProperty already present in partProperties");
        }

        if (!propertyRefExists(partProperty)) {
            doAddPropertyRef(partProperty);
        } else {
            LOG.debug("partProperty already present in property refs");
        }
    }

    @Transient
    public void removeProperty(PartProperty partProperty) {
        if (partProperty == null) {
            LOG.debug("partProperty is null");
            return;
        }

        PartProperty existing = getPropertyByName(partProperty);
        if (existing != null) {
            this.partProperties.remove(existing);
            if (propertyRefExists(existing)) {
                doRemovePropertyRef(existing);
            } else {
                LOG.debug("partProperty [{}] does not exist in ref collection.", partProperty);
            }
        } else {
            LOG.debug("partProperty not present in partProperties");
        }
    }

    /**
     * Builds the payload data handler from the stored content.
     * Called after the part properties are loaded, because they decide if the stored content is decompressed.
     */
    public void loadBinary() {
        final PartInfoService partInfoService = SpringContextProvider.getApplicationContext().getBean("partInfoServiceImpl", PartInfoService.class);
        partInfoService.loadBinaryData(this);
    }

    public Description getDescription() {
        return this.description;
    }

    public void setDescription(final Description value) {
        this.description = value;
    }

    public String getHref() {
        return this.href;
    }

    public void setHref(final String value) {
        this.href = value;
    }

    @Transient
    public long getLength() {
        return length;
    }

    @Transient
    public void setLength(long length) {
        this.length = length;
    }

    public void setPartOrder(int partOrder) {
        this.partOrder = partOrder;
    }

    public int getPartOrder() {
        return partOrder;
    }

    @Override
    public String toString() {
        return new ToStringBuilder(this)
                .append("description", description)
                .append("partProperties", partProperties)
                .append("href", href)
                .append("binaryData", binaryData)
                .append("fileName", fileName)
                .append("inBody", inBody)
                .append("payloadDatahandler", payloadDatahandler)
                .append("mime", mime)
                .append("type", type)
                .append("processingState", processingState)
                .append("processingDetail", processingDetail)
                .toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;

        if (o == null || !(o instanceof PartInfo)) return false;

        PartInfo partInfo = (PartInfo) o;

        return new EqualsBuilder()
                .append(description, partInfo.getDescription())
                //.append(partProperties, partInfo.getPartProperties())
                .append(href, partInfo.getHref())
                .isEquals();
    }

    @Override
    public int hashCode() {
        return new HashCodeBuilder(17, 37)
                .append(getDescription())
                // .append(getPartProperties())
                .append(getHref())
                .toHashCode();
    }

    @Override
    public int compareTo(final PartInfo o) {
        return this.hashCode() - o.hashCode();
    }

    private boolean propertiesExist(Set<PartProperty> partProperties) {
        if (this.partPropertyRefs == null && partProperties == null) {
            LOG.debug("partProperties and partPropertyRefs are null->true");
            return true;
        }
        if (this.partPropertyRefs == null || partProperties == null) {
            LOG.debug("partProperties or partPropertyRefs are null->false");
            return false;
        }
        if (this.partPropertyRefs.size() != partProperties.size()) {
            LOG.debug("partProperties size different than partPropertyRefs size->false");
            return false;
        }
        List<Long> l1 = partProperties.stream().map(prop -> prop.getEntityId()).collect(Collectors.toList());
        List<Long> l2 = this.partPropertyRefs.stream().map(ref -> ref.propertyId).collect(Collectors.toList());
        return CollectionUtils.isEqualCollection(l1, l2);
    }

    private boolean propertyRefExists(PartProperty partProperty) {
        if (this.partPropertyRefs == null) {
            return false;
        }
        return this.partPropertyRefs.stream().anyMatch(ref -> ref.propertyId == partProperty.getEntityId());
    }

    private void doAddPropertyRef(PartProperty partProperty) {
        PartPropertyRef partPropertyRef = new PartPropertyRef();
        partPropertyRef.setPropertyId(partProperty.getEntityId());
        partPropertyRef.setPartInfo(this);
        if (partPropertyRefs == null) {
            this.partPropertyRefs = new HashSet<>();
        }
        this.partPropertyRefs.add(partPropertyRef);
    }

    private void doRemovePropertyRef(PartProperty partProperty) {
        Optional<PartPropertyRef> propertyRef = this.partPropertyRefs.stream()
                .filter(ref -> ref.propertyId == partProperty.getEntityId())
                .findFirst();
        if (propertyRef.isPresent()) {
            this.partPropertyRefs.remove(propertyRef.get());
        }
    }

    private boolean propertyExists(PartProperty partProperty) {
        return getPropertyByName(partProperty) != null;
    }

    private PartProperty getPropertyByName(PartProperty partProperty) {
        if (this.partProperties == null)
            return null;

        Optional<PartProperty> propRef = this.partProperties.stream().filter(prop -> Objects.equals(prop.getName(), partProperty.getName())).findFirst();
        if (!propRef.isPresent()) {
            return null;
        }
        return propRef.get();
    }

    public String getPayloadManagerSPI() {
        return payloadManagerSPI;
    }

    public void setPayloadManagerSPI(String payloadManagerSPI) {
        this.payloadManagerSPI = payloadManagerSPI;
    }

    public Boolean getEncrypted() {
        return encrypted;
    }

    public void setEncrypted(Boolean encrypted) {
        this.encrypted = encrypted;
    }

    public Long getMaxSize() {
        return maxSize;
    }

    public void setMaxSize(Long maxSize) {
        this.maxSize = maxSize;
    }

    public PayloadType getType() {
        return type;
    }

    public void setType(PayloadType type) {
        this.type = type;
    }

    public PayloadProcessingState getProcessingState() {
        return processingState;
    }

    public void setProcessingState(PayloadProcessingState processingState) {
        this.processingState = processingState;
    }

    public String getProcessingDetail() {
        return processingDetail;
    }

    public void setProcessingDetail(String processingDetail) {
        this.processingDetail = processingDetail;
    }

    /**
     * @deprecated use {@link #getType()}.
     */
    @Deprecated
    public PayloadType getPayloadType() {
        return getType();
    }

    /**
     * @deprecated use {@link #setType(PayloadType)}.
     */
    @Deprecated
    public void setPayloadType(PayloadType payloadType) {
        setType(payloadType);
    }

    /**
     * @deprecated use {@link #getProcessingState()}.
     */
    @Deprecated
    public PayloadProcessingState getPayloadProcessingState() {
        return getProcessingState();
    }

    /**
     * @deprecated use {@link #setProcessingState(PayloadProcessingState)}.
     */
    @Deprecated
    public void setPayloadProcessingState(PayloadProcessingState payloadProcessingState) {
        setProcessingState(payloadProcessingState);
    }

    /**
     * @deprecated use {@link #getProcessingDetail()}.
     */
    @Deprecated
    public String getPayloadProcessingDetail() {
        return getProcessingDetail();
    }

    /**
     * @deprecated use {@link #setProcessingDetail(String)}.
     */
    @Deprecated
    public void setPayloadProcessingDetail(String payloadProcessingDetail) {
        setProcessingDetail(payloadProcessingDetail);
    }

}
