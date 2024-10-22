package eu.domibus.core.payload.persistence;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.message.compression.CompressionService;
import eu.domibus.core.message.dictionary.PartPropertyDictionaryService;
import eu.domibus.core.payload.persistence.filesystem.PayloadFileStorage;
import eu.domibus.core.payload.persistence.filesystem.PayloadFileStorageProvider;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.xml.security.c14n.CanonicalizationException;
import org.apache.xml.security.c14n.Canonicalizer;
import org.apache.xml.security.c14n.InvalidCanonicalizerException;
import org.apache.xml.security.parser.XMLParserException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.CipherOutputStream;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_ATTACHMENT_DIGEST_ACTIVE;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class FileSystemPayloadPersistence implements PayloadPersistence {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(FileSystemPayloadPersistence.class);

    public static final String PAYLOAD_EXTENSION = ".payload";
    public static final String XML_PAYLOAD_CANONICALIZE_METHOD = "http://www.w3.org/2001/10/xml-exc-c14n#";

    @Autowired
    protected PayloadFileStorageProvider storageProvider;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected PartPropertyDictionaryService partPropertyDictionaryService;

    @Autowired
    protected BackendNotificationService backendNotificationService;

    @Autowired
    protected CompressionService compressionService;

    @Autowired
    protected PayloadPersistenceHelper payloadPersistenceHelper;

    @Autowired
    protected PayloadEncryptionService encryptionService;

    @Override
    public void storeIncomingPayload(PartInfo partInfo, UserMessage userMessage, LegConfiguration legConfiguration) throws IOException {
        if (StringUtils.isBlank(partInfo.getFileName())) {
            PayloadFileStorage currentStorage = storageProvider.getCurrentStorage();
            final Boolean encryptionActive = payloadPersistenceHelper.isPayloadEncryptionActive(userMessage);
            saveIncomingPayloadToDisk(partInfo, currentStorage, encryptionActive);
        } else {
            LOG.debug("Incoming payload [{}] is already saved on file disk under [{}]", partInfo.getHref(), partInfo.getFileName());
        }

        payloadPersistenceHelper.validatePayloadSize(legConfiguration, partInfo.getLength());
    }

    protected void saveIncomingPayloadToDisk(PartInfo partInfo, PayloadFileStorage currentStorage, final Boolean encryptionActive) throws IOException {
        LOG.debug("Saving incoming payload [{}] to file disk", partInfo.getHref());

        final File attachmentStore = new File(currentStorage.getStorageDirectory(), UUID.randomUUID().toString() + PAYLOAD_EXTENSION);
        partInfo.setFileName(attachmentStore.getAbsolutePath());
        try (final InputStream inputStream = partInfo.getPayloadDatahandler().getInputStream()) {
            final long fileLength = saveIncomingFileToDisk(partInfo, attachmentStore, inputStream, encryptionActive);
            partInfo.setLength(fileLength);
            partInfo.setEncrypted(encryptionActive);

            //initialize the payloadDatahandler with the binaryData in order to avoid that the payload is decompressed again
            partInfo.loadBinary();
        }

        LOG.debug("Finished saving incoming payload [{}] to file disk", partInfo.getHref());
    }

    protected long saveIncomingFileToDisk(PartInfo partInfo, File file, InputStream is, final Boolean encryptionActive) throws IOException {
        OutputStream outputStream = null;
        try {
            outputStream = new FileOutputStream(file);//NOSONAR the stream is closed in the finally block

            final String mime = getMimeType(partInfo);
            final boolean isXmlPayload = StringUtils.contains(mime, "xml");

            final String partInfoDigestValueFromUserMessage = getDigestValue(partInfo);

            if (partInfo.getCompressed()) {
                is = new GZIPInputStream(is);//todo make sure to close streams properly
            }

            // Create a MessageDigest instance for SHA-256
            MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");;
            byte[] inputContentByteArray = null;
            if (StringUtils.isNotBlank(partInfoDigestValueFromUserMessage)) {
                if (!isXmlPayload) {

                    is = new DigestInputStream(is, messageDigest);
                } else {
                    inputContentByteArray = IOUtils.toByteArray(is);
                    is = new ByteArrayInputStream(inputContentByteArray);
                }

            }

            if (encryptionActive) {
                LOG.debug("Using encryption for file [{}]", file);
                final Cipher encryptCipherForPayload = encryptionService.getEncryptCipherForPayload();
                outputStream = new CipherOutputStream(outputStream, encryptCipherForPayload);
            }

            final long total = IOUtils.copy(is, outputStream, DEFAULT_BUFFER_SIZE);
            outputStream.flush();
            LOG.debug("Done writing file [{}]. Written [{}] bytes.", file.getName(), total);

            if (StringUtils.isNotBlank(partInfoDigestValueFromUserMessage)) {
                String calculatedDigestBytesBase64 = null;
                if (!isXmlPayload) {
                    final byte[] calculatedDigestBytes = messageDigest.digest();
                    final byte[] calculatedDigestBytesBase64Bytes = Base64.encodeBase64(calculatedDigestBytes);
                    calculatedDigestBytesBase64 = new String(calculatedDigestBytesBase64Bytes, StandardCharsets.UTF_8);
                } else {
                    try {
                        Canonicalizer canonicalizer = Canonicalizer.getInstance(XML_PAYLOAD_CANONICALIZE_METHOD);
                        final ByteArrayOutputStream xmlContentCanonicalized = new ByteArrayOutputStream();
                        canonicalizer.canonicalize(inputContentByteArray, xmlContentCanonicalized, true);
                        messageDigest.update(xmlContentCanonicalized.toByteArray());
                        final byte[] calculatedDigestBytes = messageDigest.digest();
                        final byte[] calculatedDigestBytesBase64Bytes = Base64.encodeBase64(calculatedDigestBytes);
                        calculatedDigestBytesBase64 = new String(calculatedDigestBytesBase64Bytes, StandardCharsets.UTF_8);
                    } catch (InvalidCanonicalizerException e) {
                        throw new RuntimeException(e);
                    } catch (XMLParserException e) {
                        throw new RuntimeException(e);
                    } catch (CanonicalizationException e) {
                        throw new RuntimeException(e);
                    }
                }

                if (!StringUtils.equalsIgnoreCase(partInfoDigestValueFromUserMessage, calculatedDigestBytesBase64)) {
                    throw new RuntimeException("Provided message digest [" + partInfoDigestValueFromUserMessage + "] does not match the calculated digest [" + calculatedDigestBytesBase64 + "]");
                }
            }

            return total;
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        } finally {
            if (outputStream != null) {
                outputStream.flush();
                outputStream.close();
            }
        }
    }

    protected String getDigestValue(PartInfo partInfo) {
        return partInfo.getPartProperties().stream()
                .filter(Objects::nonNull)
                .filter(partProperty -> StringUtils.equalsIgnoreCase(partProperty.getName(), MessageConstants.DIGEST_VALUE_UNCOMPRESSED))
                .findFirst()
                .map(PartProperty::getValue)
                .orElse(null);

    }

    @Override
    public void storeOutgoingPayload(PartInfo partInfo, UserMessage userMessage, LegConfiguration legConfiguration, String backendName) throws IOException, EbMS3Exception {
        //message fragment files are already saved on the file system
        if (!userMessage.isMessageFragment()) {
            PayloadFileStorage currentStorage = storageProvider.getCurrentStorage();
            saveOutgoingPayloadToDisk(partInfo, userMessage, legConfiguration, currentStorage, backendName);
        }
    }

    protected void saveOutgoingPayloadToDisk(PartInfo partInfo, UserMessage userMessage, LegConfiguration legConfiguration, PayloadFileStorage currentStorage, String backendName) throws IOException, EbMS3Exception {
        LOG.debug("Saving outgoing payload [{}] to file disk", partInfo.getHref());
        final String originalFileName = partInfo.getFileName();
        try (InputStream is = partInfo.getPayloadDatahandler().getInputStream()) {

            backendNotificationService.notifyPayloadSubmitted(userMessage, originalFileName, partInfo, backendName);

            final File attachmentStore = new File(currentStorage.getStorageDirectory(), UUID.randomUUID().toString() + PAYLOAD_EXTENSION);
            partInfo.setFileName(attachmentStore.getAbsolutePath());

            final Boolean encryptionActive = payloadPersistenceHelper.isPayloadEncryptionActive(userMessage);
            final long fileLength = saveOutgoingFileToDisk(attachmentStore, partInfo, is, userMessage, legConfiguration, encryptionActive);
            partInfo.setLength(fileLength);
            partInfo.setEncrypted(encryptionActive);

            payloadPersistenceHelper.validatePayloadSize(legConfiguration, partInfo.getLength());
            LOG.debug("Finished saving outgoing payload [{}] to file disk", partInfo.getHref());
        }
        backendNotificationService.notifyPayloadProcessed(userMessage, originalFileName, partInfo, backendName);

    }

    protected long saveOutgoingFileToDisk(File file, PartInfo partInfo, InputStream is, UserMessage userMessage, final LegConfiguration legConfiguration, final Boolean encryptionActive) throws IOException, EbMS3Exception {
        boolean useCompression = compressionService.handleCompression(userMessage.getMessageId(), partInfo, legConfiguration);
        LOG.debug("Compression for message with id: [{}] applied: [{}]", userMessage.getMessageId(), useCompression);

        OutputStream outputStream = null;
        try {
            outputStream = new FileOutputStream(file); //NOSONAR the stream is closed in the finally block

            MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");

            if (encryptionActive) {
                LOG.debug("Using encryption for file [{}]", file);
                final Cipher encryptCipherForPayload = encryptionService.getEncryptCipherForPayload();
                outputStream = new CipherOutputStream(outputStream, encryptCipherForPayload); //NOSONAR the stream is closed in the finally block
            }

            if (useCompression) {
                LOG.debug("Using compression for storing the file [{}]", file);
                outputStream = new GZIPOutputStream(outputStream); //NOSONAR the stream is closed in the finally block
            }

            final String mime = getMimeType(partInfo);
            final boolean isXmlPayload = StringUtils.contains(mime, "xml");
            boolean calculateDigest = domibusPropertyProvider.getBooleanProperty(DOMIBUS_ATTACHMENT_DIGEST_ACTIVE);
            if (calculateDigest) {
                //for xml payloads we need to canonicalize the content before calculating the digest
                if (!isXmlPayload) {


                    // Wrap the original OutputStream in a DigestOutputStream
                    DigestOutputStream digestOutputStream = new DigestOutputStream(outputStream, messageDigest);
                    outputStream = digestOutputStream;
                }
            }

            byte[] inputContentByteArray = null;
            if (isXmlPayload) {
                inputContentByteArray = IOUtils.toByteArray(is);
                is = new ByteArrayInputStream(inputContentByteArray);
            }

            final long total = IOUtils.copy(is, outputStream, PayloadPersistence.DEFAULT_BUFFER_SIZE);

            if (calculateDigest) {
                String calculatedDigestBytesBase64 = null;
                if (!isXmlPayload) {
                    //the digest is calculated while writing the file
                    final byte[] calculatedDigestBytes = messageDigest.digest();
                    final byte[] calculatedDigestBytesBase64Bytes = Base64.encodeBase64(calculatedDigestBytes);
                    calculatedDigestBytesBase64 = new String(calculatedDigestBytesBase64Bytes, StandardCharsets.UTF_8);
                } else {
                    //we need to canonicalize the content before calculating the digest
                    try {
                        Canonicalizer canonicalizer = Canonicalizer.getInstance(XML_PAYLOAD_CANONICALIZE_METHOD);
                        final ByteArrayOutputStream xmlContentCanonicalized = new ByteArrayOutputStream();
                        canonicalizer.canonicalize(inputContentByteArray, xmlContentCanonicalized, true);
                        messageDigest.update(xmlContentCanonicalized.toByteArray());
                        final byte[] calculatedDigestBytes = messageDigest.digest();
                        final byte[] calculatedDigestBytesBase64Bytes = Base64.encodeBase64(calculatedDigestBytes);
                        calculatedDigestBytesBase64 = new String(calculatedDigestBytesBase64Bytes, StandardCharsets.UTF_8);
                    } catch (InvalidCanonicalizerException e) {
                        throw new RuntimeException(e);
                    } catch (XMLParserException e) {
                        throw new RuntimeException(e);
                    } catch (CanonicalizationException e) {
                        throw new RuntimeException(e);
                    }
                }

                Set<PartProperty> partProperties = partInfo.getPartProperties();
                if (partProperties == null) {
                    partProperties = new HashSet<>();
                    partInfo.setPartProperties(partProperties);
                }


                //we need to mark part info properties that are changing at each request so that they are not persisted in the database
                final PartProperty digestValueUncompressed = partPropertyDictionaryService.findOrCreatePartProperty(MessageConstants.DIGEST_VALUE_UNCOMPRESSED, calculatedDigestBytesBase64, null);
                partProperties.add(digestValueUncompressed);

                final PartProperty digestMethodUncompressed = partPropertyDictionaryService.findOrCreatePartProperty(MessageConstants.DIGEST_METHOD_UNCOMPRESSED, "http://www.w3.org/2001/04/xmlenc#sha256", null);
                partProperties.add(digestMethodUncompressed);
            }

            LOG.debug("Done writing file [{}]. Written [{}] bytes.", file.getName(), total);
            return total;
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        } finally {
            if (outputStream != null) {
                outputStream.flush();
                outputStream.close();
            }
        }
    }

    //get the mimeType part info property value
    protected String getMimeType(PartInfo partInfo) {
        return partInfo.getPartProperties().stream()
                .filter(Objects::nonNull)
                .filter(partProperty -> StringUtils.equalsIgnoreCase(partProperty.getName(), UserMessageDefaultService.MIME_TYPE))
                .findFirst()
                .map(PartProperty::getValue)
                .orElse(null);
    }

    protected PartProperty create(String name, String value) {
        PartProperty newProperty = new PartProperty();
        newProperty.setName(name);
        newProperty.setValue(value);
        return newProperty;
    }

}
