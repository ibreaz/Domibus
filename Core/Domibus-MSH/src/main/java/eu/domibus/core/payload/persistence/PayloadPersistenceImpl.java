package eu.domibus.core.payload.persistence;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomainsAware;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.compression.CompressionService;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.output.CountingOutputStream;
import org.apache.commons.lang3.BooleanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.CipherOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_FILE_SYSTEM_FOLDER_ADDED_MINUTES;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class PayloadPersistenceImpl implements PayloadPersistence, DomainsAware {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PayloadPersistenceImpl.class);

    public static final String PAYLOAD_EXTENSION = ".payload";

    @Autowired
    protected BackendNotificationService backendNotificationService;

    @Autowired
    protected CompressionService compressionService;

    @Autowired
    protected PayloadPersistenceHelper payloadPersistenceHelper;

    @Autowired
    protected PayloadEncryptionService payloadEncryptionActive;

    @Autowired
    DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Autowired
    protected DomainService domainService;

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    private DomibusPropertyProviderImpl domibusPropertyProvider;

    @Override
    public void initializePayloadPersistence() {
        LOG.info("Initializing payload storage providers");

        final List<Domain> domains = domainService.getDomains();
        for (Domain domain : domains) {
            final DomibusPayloadManagerSpi domibusPayloadManagerSpi = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpi(domain);
            try {
                domibusPayloadManagerSpi.initialize(domain.getCode());
            } catch (Exception e) {
                LOG.error("Error initializing payload persistence for domain [" + domain + "]", e);
            }
        }
    }

    @Override
    public void storeIncomingPayload(PartInfo partInfo, UserMessage userMessage, LegConfiguration legConfiguration) throws IOException {
        final boolean encryptionActive = BooleanUtils.isTrue(payloadEncryptionActive.isPayloadEncryptionActive(userMessage));
        saveIncomingPayload(partInfo, encryptionActive);
    }

    protected void saveIncomingPayload(PartInfo partInfo, final boolean encryptionActive) throws IOException {
        final DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain();
        final String payloadManagerSpiForCurrentDomainIdentifier = domibusPayloadManagerSpiForCurrentDomain.getIdentifier();
        LOG.debug("Saving incoming payload [{}] using persistence [{}]", partInfo.getHref(), payloadManagerSpiForCurrentDomainIdentifier);
        final String payloadRelativeLocation = createPayloadRelativeLocation();

        final boolean storedInDatabase = domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase();

        try (final InputStream inputStream = partInfo.getPayloadDatahandler().getInputStream()) {
            FileWriteResult fileWriteResult = saveIncomingFile(payloadRelativeLocation, inputStream, encryptionActive, domibusPayloadManagerSpiForCurrentDomain, partInfo.getCompressed());
            partInfo.setLength(fileWriteResult.getTotalWrittenBytes());
            partInfo.setEncrypted(encryptionActive);
            partInfo.setPayloadManagerSPI(payloadManagerSpiForCurrentDomainIdentifier);

            if (storedInDatabase) {
                partInfo.setFileName(null);
                partInfo.setBinaryData(fileWriteResult.getBinaryData());
            } else {
                final Domain currentDomain = domainContextProvider.getCurrentDomain();
                //SPI get absolute location
                final String absolutePayloadLocation = domibusPayloadManagerSpiForCurrentDomain.getAbsolutePayloadLocation(currentDomain.getCode(), payloadRelativeLocation);
                partInfo.setFileName(absolutePayloadLocation);
            }

            //initialize the payloadDatahandler with the binaryData in order to avoid that the payload is decompressed again
            partInfo.loadBinary();
        }

        LOG.debug("Finished saving incoming payload [{}]", partInfo.getHref());
        if (storedInDatabase) {
            LOG.businessInfo(DomibusMessageCode.BUS_PAYLOAD_PERSISTED_IN_DB, partInfo.getHref());
        } else {
            LOG.businessInfo(DomibusMessageCode.BUS_PAYLOAD_PERSISTED_ON_FILE_SYSTEM, partInfo.getHref());
        }
    }

    protected String createPayloadRelativeLocation() {
        final String uuid = UUID.randomUUID() + PAYLOAD_EXTENSION;
        Integer addedMinutes = domibusPropertyProvider.getIntegerProperty(DOMIBUS_PAYLOAD_FILE_SYSTEM_FOLDER_ADDED_MINUTES);
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        String relativePath = payloadPersistenceHelper.getPayloadFolder(now.plusMinutes(addedMinutes)) + uuid;
        LOG.debug("Created relative location [{}] with time [{}] + [{}]", relativePath, now.format(DateTimeFormatter.ISO_ZONED_DATE_TIME), addedMinutes);

        return relativePath;
    }

    private FileWriteResult saveIncomingFile(String relativeFileLocation,
                                             InputStream inputStream,
                                             boolean encryptionActive,
                                             DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain,
                                             Boolean compressed) throws IOException {

        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        if (BooleanUtils.isTrue(compressed)) {
            // Uncompress the inputStream so IOUtils.copy returns the length of the uncompressed data
            inputStream = new GZIPInputStream(inputStream);
        }

        OutputStream originalOutputStream = null;
        OutputStream outputStream = null;
        try {
            originalOutputStream = domibusPayloadManagerSpiForCurrentDomain.getStreamForStoringPayload(currentDomain.getCode(), relativeFileLocation);
            outputStream = originalOutputStream;

            if (encryptionActive) {
                LOG.debug("Using encryption for file [{}]", relativeFileLocation);
                final Cipher encryptCipherForPayload = payloadEncryptionActive.getEncryptCipherForPayload();
                outputStream = new CipherOutputStream(outputStream, encryptCipherForPayload);
            }
            if (BooleanUtils.isTrue(compressed)) {
                // Uncompress the inputStream so IOUtils.copy returns the length of the uncompressed data
                outputStream = new GZIPOutputStream(outputStream);
            }
            final long total = IOUtils.copy(inputStream, outputStream, DEFAULT_BUFFER_SIZE);
            LOG.debug("Done writing file [{}]. Written [{}] bytes.", relativeFileLocation, total);

            if (domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase()) {
                // Finalize wrapper streams before reading DB bytes so compression trailers and AEAD tags are written.
                outputStream.flush();
                outputStream.close();
                outputStream = null;
                //we need to get the byte array from the underlying ByteArrayOutputStream so that we can write the bytes in the database
                ByteArrayOutputStream byteArrayOutputStream = (ByteArrayOutputStream) originalOutputStream;
                final byte[] byteArray = byteArrayOutputStream.toByteArray();
                return new FileWriteResult(total, byteArray);
            } else {
                return new FileWriteResult(total, null);
            }
        } finally {
            if (outputStream != null) {
                outputStream.flush();
                outputStream.close();
            }
        }
    }

    @Override
    public void storeOutgoingPayload(PartInfo partInfo, UserMessage userMessage, LegConfiguration legConfiguration, String backendName) throws IOException, EbMS3Exception {
        storeOutgoingPayload(partInfo, userMessage, legConfiguration, backendName, eu.domibus.common.PayloadType.INLINE);
    }

    @Override
    public void storeOutgoingPayload(PartInfo partInfo, UserMessage userMessage, LegConfiguration legConfiguration, String backendName, eu.domibus.common.PayloadType payloadType) throws IOException, EbMS3Exception {
        //message fragment files are already saved on the file system
        if (!userMessage.isMessageFragment()) {
            saveOutgoingPayload(partInfo, userMessage, legConfiguration, backendName, payloadType);
        }
    }

    protected void saveOutgoingPayload(PartInfo partInfo,
                                       UserMessage userMessage,
                                       LegConfiguration legConfiguration,
                                       String backendName,
                                       eu.domibus.common.PayloadType payloadType) throws IOException, EbMS3Exception {
        final DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain();
        final String payloadManagerSpiForCurrentDomainIdentifier = domibusPayloadManagerSpiForCurrentDomain.getIdentifier();

        LOG.debug("Saving outgoing payload [{}] for file", partInfo.getHref());
        final String originalFileName = partInfo.getFileName();

        // Convert PayloadType from plugin API to internal API for notification service
        final eu.domibus.api.model.PayloadType internalPayloadType = eu.domibus.api.model.PayloadType.valueOf(payloadType.name());
        eu.domibus.api.model.PayloadProcessingSupport.apply(partInfo, internalPayloadType, eu.domibus.api.model.PayloadProcessingState.IN_PROGRESS);

        try (InputStream is = partInfo.getPayloadDatahandler().getInputStream()) {
            // PayloadSubmittedEvent ownership:
            // - INLINE: emitted here (submission path)
            // - MANUAL_UPLOAD: emitted here (upload request path)
            // - REFERENCE: emitted by AsyncPayloadDownloadServiceImpl when async download starts
            //   (skip here to avoid duplicate PayloadSubmittedEvent for REFERENCE)
            if (internalPayloadType != eu.domibus.api.model.PayloadType.REFERENCE) {
                backendNotificationService.notifyPayloadSubmitted(userMessage, originalFileName, partInfo, backendName, legConfiguration.isAsyncNotification(), internalPayloadType);
            } else {
                LOG.debug("Skipping PayloadSubmittedEvent for REFERENCE - async download service will emit it");
            }

            final boolean storedInDatabase = domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase();
            final String payloadRelativeLocation = createPayloadRelativeLocation();

            final Boolean encryptionActive = payloadEncryptionActive.isPayloadEncryptionActive(userMessage);
            FileWriteResult fileWriteResult = saveOutgoingFile(payloadRelativeLocation, partInfo, is, userMessage, legConfiguration, encryptionActive, domibusPayloadManagerSpiForCurrentDomain);
            partInfo.setLength(fileWriteResult.getTotalWrittenBytes());
            partInfo.setEncrypted(encryptionActive);
            partInfo.setPayloadManagerSPI(payloadManagerSpiForCurrentDomainIdentifier);

            if (storedInDatabase) {
                partInfo.setFileName(null);
                partInfo.setBinaryData(fileWriteResult.getBinaryData());
            } else {
                final Domain currentDomain = domainContextProvider.getCurrentDomain();
                final String absolutePayloadLocation = domibusPayloadManagerSpiForCurrentDomain.getAbsolutePayloadLocation(currentDomain.getCode(), payloadRelativeLocation);
                partInfo.setFileName(absolutePayloadLocation);
            }
            payloadPersistenceHelper.validatePayloadSize(partInfo, false);
            eu.domibus.api.model.PayloadProcessingSupport.apply(partInfo, internalPayloadType, eu.domibus.api.model.PayloadProcessingState.COMPLETED);
            LOG.debug("Finished saving outgoing payload [{}] for file", partInfo.getHref());
        }

        // PayloadProcessedEvent ownership:
        // - INLINE: emitted here after payload is stored
        // - MANUAL_UPLOAD: emitted by PartInfoServiceImpl after DB commit
        // - REFERENCE: emitted by PartInfoServiceImpl after DB commit
        //
        // This ensures one PayloadProcessedEvent per payload, emitted from the flow that owns
        // final status transition for that payload type.
        if (internalPayloadType == eu.domibus.api.model.PayloadType.INLINE) {
            backendNotificationService.notifyPayloadProcessed(userMessage, originalFileName, partInfo, backendName, legConfiguration.isAsyncNotification(), internalPayloadType);
        } else {
            LOG.debug("Skipping PayloadProcessedEvent for {} - will be sent by PartInfoServiceImpl after DB commit", internalPayloadType);
        }
    }

    protected FileWriteResult saveOutgoingFile(String relativeFileLocation,
                                               PartInfo partInfo,
                                               InputStream is,
                                               UserMessage userMessage,
                                               final LegConfiguration legConfiguration,
                                               final Boolean encryptionActive,
                                               DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain) throws IOException, EbMS3Exception {
        boolean useCompression = compressionService.handleCompression(userMessage.getMessageId(), partInfo, legConfiguration);
        LOG.debug("Compression for message with id: [{}] applied: [{}]", userMessage.getMessageId(), useCompression);
        partInfo.setCompressed(useCompression);

        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        OutputStream originalOutputStream = null;
        CountingOutputStream countingOutputStream = null;
        OutputStream outputStream = null;
        long totalWrittenBytes = 0;
        try {
            originalOutputStream = domibusPayloadManagerSpiForCurrentDomain.getStreamForStoringPayload(currentDomain.getCode(), relativeFileLocation);//NOSONAR the stream is closed in the finally block
            countingOutputStream = new CountingOutputStream(originalOutputStream);
            outputStream = countingOutputStream;

            if (encryptionActive) {
                LOG.debug("Using encryption for file [{}]", relativeFileLocation);
                final Cipher encryptCipherForPayload = payloadEncryptionActive.getEncryptCipherForPayload();
                outputStream = new CipherOutputStream(outputStream, encryptCipherForPayload); //NOSONAR the stream is closed in the finally block
            }

            if (useCompression) {
                LOG.debug("Using compression for storing the file [{}]", relativeFileLocation);
                outputStream = new GZIPOutputStream(outputStream); //NOSONAR the stream is closed in the finally block
            }

            PayloadSizeValidatingOutputStream validatingOutputStream = new PayloadSizeValidatingOutputStream(outputStream, partInfo);
            totalWrittenBytes = IOUtils.copy(is, validatingOutputStream, PayloadPersistence.DEFAULT_BUFFER_SIZE);
            LOG.debug("Done writing file [{}]. Written [{}] bytes.", partInfo.getHref(), totalWrittenBytes);
        } finally {
            if (outputStream != null) {
                outputStream.flush();
                outputStream.close();
            }
        }

        // This represents the final size written to the disk/database (after compression and/or encryption, if any).
        long finalWrittenBytes = countingOutputStream.getByteCount();

        if (domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase()) {
            LOG.info("Outgoing payload sizes for message [{}]: original=[{}] bytes, final=[{}] bytes", userMessage.getMessageId(), totalWrittenBytes, finalWrittenBytes);
            //we need to get the byte array from the underlying ByteArrayOutputStream so that we can write the bytes in the database
            ByteArrayOutputStream byteArrayOutputStream = (ByteArrayOutputStream) originalOutputStream;
            final byte[] byteArray = byteArrayOutputStream.toByteArray();
            return new FileWriteResult(totalWrittenBytes, byteArray);
        } else {
            String fileName = new java.io.File(relativeFileLocation).getName();
            LOG.info("Done writing file [{}]. Original size: [{}] bytes, Final size: [{}] bytes.", fileName, totalWrittenBytes, finalWrittenBytes);
            return new FileWriteResult(totalWrittenBytes, null);
        }
    }

    @Override
    public void onDomainAdded(Domain domain) {
        LOG.info("Initializing payload storage provider for domain [{}]", domain.getCode());

        final DomibusPayloadManagerSpi domibusPayloadManagerSpi = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpi(domain);
        domibusPayloadManagerSpi.initialize(domain.getCode());

        LOG.info("Finished initializing payload storage provider for domain [{}]", domain.getCode());
    }

    @Override
    public void onDomainRemoved(Domain domain) {

    }

    private class PayloadSizeValidatingOutputStream extends FilterOutputStream {

        private final PartInfo partInfo;
        private long totalWrittenBytes;

        private PayloadSizeValidatingOutputStream(OutputStream outputStream, PartInfo partInfo) {
            super(outputStream);
            this.partInfo = partInfo;
        }

        @Override
        public void write(int value) throws IOException {
            validateNextWrite(1);
            out.write(value);
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            validateNextWrite(length);
            out.write(buffer, offset, length);
        }

        private void validateNextWrite(int bytesToWrite) {
            totalWrittenBytes += bytesToWrite;
            payloadPersistenceHelper.validatePayloadSize(partInfo, totalWrittenBytes, false);
        }
    }

    private static class FileWriteResult {
        long totalWrittenBytes;
        byte[] binaryData;

        public FileWriteResult(long totalWrittenBytes, byte[] binaryData) {
            this.totalWrittenBytes = totalWrittenBytes;
            this.binaryData = binaryData;
        }

        public long getTotalWrittenBytes() {
            return totalWrittenBytes;
        }

        public byte[] getBinaryData() {
            return binaryData;
        }
    }

}
