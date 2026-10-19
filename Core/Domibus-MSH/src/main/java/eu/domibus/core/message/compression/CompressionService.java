package eu.domibus.core.message.compression;

import eu.domibus.api.message.compression.DecompressionDataSource;
import eu.domibus.api.model.*;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.message.dictionary.PartPropertyDictionaryService;
import eu.domibus.core.message.splitandjoin.SplitAndJoinConfigurationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * This class is responsible for compression handling of incoming and outgoing ebMS3 messages.
 *
 * @author Christian Koch, Stefan Mueller
 * @since 3.0
 */
@Service
public class CompressionService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(CompressionService.class);

    public static final String NO_MIME_TYPE_FOUND_FOR_PAYLOAD_WITH_CID = "No mime type found for payload with cid: [%s]";

    private final CompressionMimeTypeBlacklist blacklist;

    protected final SplitAndJoinConfigurationService splitAndJoinConfigurationService;

    protected final PartPropertyDictionaryService partPropertyDictionaryService;

    protected final DomibusPropertyProvider domibusPropertyProvider;

    public CompressionService(CompressionMimeTypeBlacklist blacklist,
                              SplitAndJoinConfigurationService splitAndJoinConfigurationService,
                              PartPropertyDictionaryService partPropertyDictionaryService,
                              DomibusPropertyProvider domibusPropertyProvider) {
        this.blacklist = blacklist;
        this.splitAndJoinConfigurationService = splitAndJoinConfigurationService;
        this.partPropertyDictionaryService = partPropertyDictionaryService;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    /**
     * This method is responsible for compression of payloads in a ebMS3 AS4 conformant way in case of {@link eu.domibus.api.model.MSHRole#SENDING}
     *
     * @param messageId           the sending {@link UserMessage} with all payloads
     * @param partInfo            the sending {@link UserMessage} with all payloads
     * @param legConfigForMessage legconfiguration for this message
     * @return {@code true} if compression was applied properly and {@code false} if compression was not enabled in the corresponding pmode
     * @throws EbMS3Exception if an problem occurs during the compression or the mimetype was missing
     */
    public boolean handleCompression(String messageId, PartInfo partInfo, final LegConfiguration legConfigForMessage) throws EbMS3Exception {
        if (partInfo == null) {
            return false;
        }

        //if compression is not necessary return false
        if (!legConfigForMessage.isCompressPayloads()) {
            LOG.debug("Compression is not configured for message [{}]", messageId);
            return false;
        }

        if (partInfo.isInBody()) {
            logCompressionSkipped(messageId, partInfo, "payloads in the SOAP body are not compressed");
            return false;
        }

        final boolean splitAndJoin = splitAndJoinConfigurationService.useSplitAndJoin(legConfigForMessage);
        if (splitAndJoin) {
            logCompressionSkipped(messageId, partInfo, "the leg uses split and join, which compresses the whole multipart message");
            return false;
        }

        if (partInfo.getPartProperties() == null && partInfo.getMime() == null) {
            LOG.businessError(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION_FAILURE_MISSING_MIME_TYPE, partInfo.getHref(), messageId);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0303)
                    .message(String.format(NO_MIME_TYPE_FOUND_FOR_PAYLOAD_WITH_CID, partInfo.getHref()))
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.SENDING)
                    .build();
        }

        final String mimeTypeProperty = findMimeTypeProperty(partInfo);
        String mimeType = mimeTypeProperty;
        if (StringUtils.isBlank(mimeType)) {
            mimeType = partInfo.getMime();
        }

        if (mimeType == null || mimeType.isEmpty()) {
            LOG.businessError(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION_FAILURE_MISSING_MIME_TYPE, partInfo.getHref(), messageId);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0303)
                    .message(String.format(NO_MIME_TYPE_FOUND_FOR_PAYLOAD_WITH_CID, partInfo.getHref()))
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.SENDING)
                    .build();
        }

        //if mimetype of payload is not considered to be compressed, skip
        if (this.blacklist.getEntries().contains(mimeType)) {
            logCompressionSkipped(messageId, partInfo, "mime type [" + mimeType + "] is on the compression blacklist");
            return false;
        }

        final PartProperty compressionProperty = partPropertyDictionaryService.findOrCreatePartProperty(MessageConstants.COMPRESSION_PROPERTY_KEY, MessageConstants.COMPRESSION_PROPERTY_VALUE, null);
        partInfo.addProperty(compressionProperty);
        addMimeTypePropertyIfMissing(partInfo, mimeTypeProperty, mimeType);
        final CompressedDataSource compressedDataSource = new CompressedDataSource(partInfo.getPayloadDatahandler().getDataSource());
        DataHandler gZipDataHandler = new DataHandler(compressedDataSource);
        partInfo.setPayloadDatahandler(gZipDataHandler);
        LOG.debug("Payload with cid: [{}] and mime type: [{}] will be compressed", partInfo.getHref(), mimeType);

        return true;
    }

    private String findMimeTypeProperty(PartInfo partInfo) {
        if (partInfo.getPartProperties() == null) {
            return null;
        }
        for (final Property property : partInfo.getPartProperties()) {
            if (Property.MIME_TYPE.equalsIgnoreCase(property.getName())) {
                return property.getValue();
            }
        }
        return null;
    }

    /**
     * A compressed payload must have the MimeType property, so that the original type is known after decompression.
     * When the property is missing, it is added with the mime type of the payload.
     */
    private void addMimeTypePropertyIfMissing(PartInfo partInfo, String mimeTypeProperty, String mimeType) {
        if (mimeTypeProperty != null) {
            return;
        }
        LOG.debug("Adding the MimeType property [{}] to the compressed payload [{}]", mimeType, partInfo.getHref());
        final PartProperty mimeTypePartProperty = partPropertyDictionaryService.findOrCreatePartProperty(Property.MIME_TYPE, mimeType, null);
        partInfo.addProperty(mimeTypePartProperty);
    }

    /**
     * Logs why a payload is sent uncompressed although its leg requires compression.
     * This is a normal case: on the wire the payload has no CompressionType property.
     */
    private void logCompressionSkipped(String messageId, PartInfo partInfo, String reason) {
        LOG.info("Payload [{}] of message [{}] is not compressed although the leg requires compression: {}", partInfo.getHref(), messageId, reason);
    }

    /**
     * This method handles decompression of payloads for messages in case of {@link eu.domibus.api.model.MSHRole#RECEIVING}
     *
     * @param userMessage         the receiving {@link UserMessage} with all payloads
     * @param legConfigForMessage processing information for the message
     * @throws EbMS3Exception if a problem occurs during the de compression or the mimetype of a compressed payload was missing
     */
    public void handleDecompression(final UserMessage userMessage, List<PartInfo> partInfoList, final LegConfiguration legConfigForMessage) throws EbMS3Exception {
        for (final PartInfo partInfo : partInfoList) {
            handlePartInfoDecompression(userMessage.getMessageId(), partInfo);
        }
    }

    private void handlePartInfoDecompression(String messageId, PartInfo partInfo) throws EbMS3Exception {
        if (partInfo.isInBody()) {
            LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_DECOMPRESSION_PART_INFO_IN_BODY, partInfo.getHref());
            return;
        }

        if (!partInfo.hasCompressionTypeProperty()) {
            LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_DECOMPRESSION_NOT_ENABLED, partInfo.getHref());
            LOG.debug("Decompression is not needed: payload is not compressed");
            return;
        }

        String mimeType = findMimeType(partInfo);

        final PartProperty compressionProperty = new PartProperty();
        compressionProperty.setName(MessageConstants.COMPRESSION_PROPERTY_KEY);
        compressionProperty.setValue(MessageConstants.COMPRESSION_PROPERTY_VALUE);
        partInfo.removeProperty(compressionProperty);

        if (mimeType == null || mimeType.isEmpty()) {
            LOG.businessError(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_DECOMPRESSION_FAILURE_MISSING_MIME_TYPE, partInfo.getHref(), messageId);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0303)
                    .message("No mime type found for payload with cid:" + partInfo.getHref())
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.RECEIVING)
                    .build();
        }
        partInfo.setCompressed(true);
        LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_DECOMPRESSION, partInfo.getHref());
        if (!domibusPropertyProvider.getBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE)) {
            LOG.debug("Property [{}] is not enabled, ", DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE);
            return;
        }

        validateDecompression(messageId, partInfo, mimeType);
    }

    private String findMimeType(PartInfo partInfo) {
        if (CollectionUtils.isEmpty(partInfo.getPartProperties())) {
            return partInfo.getMime();
        }
        String mimeType = partInfo.getMimeProperty();
        if (StringUtils.isBlank(mimeType)) {
            return partInfo.getMime();
        }
        return mimeType;
    }

    /**
     * Validates that the compressed payload can be fully decompressed without errors.
     * {@link DecompressionDataSource} is used to apply the appropriate decompressor for the MIME type.
     * The stream is read in chunks without buffering the full uncompressed content into memory
     * (avoiding ByteArrayOutputStream) to prevent {@link OutOfMemoryError} on large attachments.
     *
     * @param messageId the message identifier
     * @param partInfo the payload part info to validate
     * @param mimeType the MIME type of the payload
     * @throws EbMS3Exception if decompression fails (EBMS:0303)
     */
    public void validateDecompression(String messageId, PartInfo partInfo, String mimeType) throws EbMS3Exception {
        LOG.debug("Property [{}] is enabled, performing decompression validation for partInfo [{}].", DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_DECOMPRESSION_VALIDATION_ACTIVE, partInfo.getHref());

        long decompressedSize = 0;
        // Stream through the decompressed content to validate stream integrity and compute decompressed size.
        // We avoid writing bytes into a ByteArrayOutputStream to prevent excessive JVM heap allocation for large files.
        try (InputStream is = new DecompressionDataSource(partInfo.getPayloadDatahandler().getDataSource(), mimeType).getInputStream()) {
            byte[] buffer = new byte[4096];
            int len;
            while ((len = is.read(buffer)) != -1) {
                decompressedSize += len;
            }
            LOG.info("Decompression validation successful for partInfo [{}], decompressed size [{}] bytes",
                    partInfo.getHref(), decompressedSize);
        } catch (IOException e) {
            LOG.businessError(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION_FAILURE, partInfo.getHref(), e);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0303)
                    .message("Decompression exception")
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.RECEIVING)
                    .build();
        }
        LOG.info("The validation of the decompression for partInfo [{}] was successful", partInfo.getHref());
    }

    private class CompressedDataSource implements DataSource {
        private DataSource ds;

        private CompressedDataSource(DataSource ds) {
            this.ds = ds;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return ds.getInputStream();
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            return ds.getOutputStream();
        }

        @Override
        public String getContentType() {
            return MessageConstants.COMPRESSION_PROPERTY_VALUE;
        }

        @Override
        public String getName() {
            return "compressed-" + ds.getName();
        }
    }
}
