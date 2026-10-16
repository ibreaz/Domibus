package eu.domibus.core.message;

import eu.domibus.api.datasource.AutoCloseFileDataSource;
import eu.domibus.api.encryption.DecryptDataSource;
import eu.domibus.api.message.compression.DecompressionDataSource;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.DomibusPayloadException;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.api.util.FileServiceUtil;
import eu.domibus.api.message.validation.UserMessageValidatorSpiService;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.payload.PayloadFailureMessageResolver;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.PayloadStorageExceptionMapper;
import eu.domibus.core.payload.persistence.PayloadPersistence;
import eu.domibus.core.payload.persistence.PayloadPersistenceHelper;
import eu.domibus.core.plugin.handler.BackendMessageValidator;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.spi.payload.DomibusPayloadManagerSpi;
import eu.domibus.core.spi.util.DeleteFolderResult;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.logging.MDCKey;
import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import jakarta.mail.util.ByteArrayDataSource;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.crypto.Cipher;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.zip.GZIPInputStream;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_SPLIT_AND_JOIN_PAYLOADS_SCHEDULE_THRESHOLD;

/**
 * @author François Gautier
 * @since 5.0
 */
@Service
public class PartInfoServiceImpl implements PartInfoService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartInfoServiceImpl.class);

    public static final String PROPERTY_PAYLOADS_SCHEDULE_THRESHOLD = DOMIBUS_DISPATCHER_SPLIT_AND_JOIN_PAYLOADS_SCHEDULE_THRESHOLD;

    protected static final Long BYTES_IN_MB = 1048576L; // 1024 * 1024

    private final PartInfoDao partInfoDao;

    private final DomainContextProvider domainContextProvider;

    private final DomibusPropertyProvider domibusPropertyProvider;

    private final DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    protected final PayloadPersistenceHelper payloadPersistenceHelper;
    private final PModeProvider pModeProvider;
    private final BackendMessageValidator backendMessageValidator;
    private final BackendNotificationService backendNotificationService;
    private final UserMessageLogDao userMessageLogDao;
    private final PayloadPersistence payloadPersistence;
    private final UserMessageLogDefaultService userMessageLogService;
    private final ErrorLogService errorLogService;
    private final PartInfoNotificationHelper partInfoNotificationHelper;
    private final UserMessageValidatorSpiService userMessageValidatorSpiService;
    private final XMLUtil xmlUtil;
    private final FileServiceUtil fileServiceUtil;
    private final PayloadFailureMessageResolver payloadFailureMessageResolver;
    private final PayloadStorageExceptionMapper payloadStorageExceptionMapper;
    private final PayloadEncryptionService payloadEncryptionService;

    public PartInfoServiceImpl(
            PartInfoDao partInfoDao,
            DomainContextProvider domainContextProvider,
            DomibusPropertyProvider domibusPropertyProvider,
            DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider,
            PayloadPersistenceHelper payloadPersistenceHelper,
            PModeProvider pModeProvider,
            BackendMessageValidator backendMessageValidator,
            BackendNotificationService backendNotificationService,
            UserMessageLogDao userMessageLogDao,
            PayloadPersistence payloadPersistence,
            UserMessageLogDefaultService userMessageLogService,
            ErrorLogService errorLogService,
            PartInfoNotificationHelper partInfoNotificationHelper,
            UserMessageValidatorSpiService userMessageValidatorSpiService,
            XMLUtil xmlUtil,
            FileServiceUtil fileServiceUtil,
            PayloadFailureMessageResolver payloadFailureMessageResolver,
            PayloadStorageExceptionMapper payloadStorageExceptionMapper,
            PayloadEncryptionService payloadEncryptionService) {
        this.partInfoDao = partInfoDao;
        this.domainContextProvider = domainContextProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domibusPayloadManagerSpiProvider = domibusPayloadManagerSpiProvider;
        this.payloadPersistenceHelper = payloadPersistenceHelper;
        this.pModeProvider = pModeProvider;
        this.backendMessageValidator = backendMessageValidator;
        this.backendNotificationService = backendNotificationService;
        this.userMessageLogDao = userMessageLogDao;
        this.payloadPersistence = payloadPersistence;
        this.userMessageLogService = userMessageLogService;
        this.errorLogService = errorLogService;
        this.partInfoNotificationHelper = partInfoNotificationHelper;
        this.userMessageValidatorSpiService = userMessageValidatorSpiService;
        this.xmlUtil = xmlUtil;
        this.fileServiceUtil = fileServiceUtil;
        this.payloadFailureMessageResolver = payloadFailureMessageResolver;
        this.payloadStorageExceptionMapper = payloadStorageExceptionMapper;
        this.payloadEncryptionService = payloadEncryptionService;
    }

    @Override
    public void create(PartInfo partInfo, UserMessage userMessage) {
        partInfo.setUserMessage(userMessage);
        partInfoDao.create(partInfo);
    }

    @Override
    @Transactional
    public List<PartInfo> findPartInfo(UserMessage userMessage) {
        List<PartInfo> partInfos = partInfoDao.findPartInfoByUserMessageEntityId(userMessage.getEntityId());
        partInfos.forEach(this::loadBinaryIfMissing);
        return partInfos;
    }

    @Override
    @Transactional(readOnly = true)
    public PartInfo findPartInfo(Long messageEntityId, String cid) {
        PartInfo partInfo = partInfoDao.findPartInfoByUserMessageEntityIdAndCid(messageEntityId, getCid(cid));
        loadBinaryIfMissing(partInfo);
        return partInfo;
    }

    protected String getCid(String cid) {
        if (StringUtils.startsWith(cid, "cid:")) {
            return cid;
        }
        return "cid:" + cid;
    }

    @Override
    @Transactional
    public List<PartInfo> findPartInfo(long entityId) {
        List<PartInfo> partInfos = partInfoDao.findPartInfoByUserMessageEntityId(entityId);
        partInfos.forEach(this::loadBinaryIfMissing);
        return partInfos;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<PartInfo>> findPartInfoForMessages(List<Long> messageEntityIds) {
        if (CollectionUtils.isEmpty(messageEntityIds)) {
            return Collections.emptyMap();
        }

        // Fetch all PartInfos in a single query
        List<PartInfo> allPartInfos = partInfoDao.findPartInfoByUserMessageEntityIds(messageEntityIds);
        allPartInfos.forEach(this::loadBinaryIfMissing);

        // Group by message entity ID
        return allPartInfos.stream()
            .collect(Collectors.groupingBy(
                        partInfo -> partInfo.getUserMessage().getEntityId()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Long findPartInfoTotalLength(long entityId) {
        List<Long> list = partInfoDao.findPartInfoLengthByUserMessageEntityId(entityId);
        return list.stream().filter(Objects::nonNull).mapToLong(Long::longValue).sum();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    @MDCKey({DomibusLogger.MDC_MESSAGE_ID, DomibusLogger.MDC_MESSAGE_ROLE, DomibusLogger.MDC_MESSAGE_ENTITY_ID})
    public void clearPayloadData(long entityId) {
        LOG.debug("Start clearing payloadData");

        List<PartInfoDto> partInfos = partInfoDao.findPartInfo(entityId);

        if (CollectionUtils.isEmpty(partInfos)) {
            LOG.debug("No payloads to clear");
            return;
        }
        clearDatabasePayloads(partInfos);
        clearFileSystemPayloads(partInfos);

        LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_DATA_CLEARED);
    }

    @Override
    public void clearFileSystemPayloadsPartInfo(final List<PartInfo> partInfos) {
        clearFileSystemPayloads(convertPartInfoToPartyInfoDto(partInfos));
    }

    private List<PartInfoDto> convertPartInfoToPartyInfoDto(List<PartInfo> partInfos) {
        return partInfos.stream().map(partInfo -> new PartInfoDto(partInfo.getEntityId(), partInfo.getFileName(), partInfo.getPayloadManagerSPI())).collect(Collectors.toList());
    }

    @Override
    public void clearFileSystemPayloads(final List<PartInfoDto> partInfos) {
        List<PartInfoDto> fileSystemPayloads = getFileSystemPayloads(partInfos);
        if (CollectionUtils.isEmpty(fileSystemPayloads)) {
            LOG.debug("No file system payloads to clear");
            return;
        }

        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        final String domainCode = currentDomain.getCode();

        for (PartInfoDto result : fileSystemPayloads) {
            final String fileNameToBeDeleted = result.getFileName();
            deletePayload(result.getPayloadSpiIdentifier(), fileNameToBeDeleted, domainCode);
        }
    }

    private void deletePayload(String payloadManagerSPIIdentifier, String fileNameToBeDeleted, String domainCode) {
        if (StringUtils.isBlank(payloadManagerSPIIdentifier)) {
            LOG.error("Could not delete payload [{}]: using payload manager is null", fileNameToBeDeleted);
            return;
        }

        LOG.debug("Getting the payload SPI manager with identifier [{}] for payload [{}]", payloadManagerSPIIdentifier, fileNameToBeDeleted);
        DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = null;
        try {
            domibusPayloadManagerSpiForCurrentDomain = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpi(payloadManagerSPIIdentifier);
        } catch (RuntimeException e) {
            LOG.error("Could not delete payload [{}] using payload manager identifier [{}]", fileNameToBeDeleted, payloadManagerSPIIdentifier, e);
            return;
        }

        LOG.debug("Deleting payload [{}] using provider [{}]", fileNameToBeDeleted, domibusPayloadManagerSpiForCurrentDomain.getIdentifier());

        try {
            domibusPayloadManagerSpiForCurrentDomain.deletePayload(domainCode, fileNameToBeDeleted);
        } catch (RuntimeException e) {
            LOG.error("Could not delete payload [{}] using payload manager identifier [{}] and class [{}]", fileNameToBeDeleted, payloadManagerSPIIdentifier, domibusPayloadManagerSpiForCurrentDomain.getClass(), e);
        }
    }

    protected List<PartInfoDto> getFileSystemPayloads(final List<PartInfoDto> partInfos) {
        Predicate<PartInfoDto> filenamePresentPredicate = getFilenameEmptyPredicate().negate();
        return getPayloads(partInfos, filenamePresentPredicate);
    }

    protected List<PartInfoDto> getPayloads(final List<PartInfoDto> partInfos, Predicate<PartInfoDto> partInfoPredicate) {
        return partInfos.stream().filter(partInfoPredicate).collect(Collectors.toList());
    }

    protected Predicate<PartInfoDto> getFilenameEmptyPredicate() {
        return partInfo -> StringUtils.isBlank(partInfo.getFileName());
    }

    @Override
    public void deletePayloadFiles(List<PartInfoDto> partInfoDtoList) {
        if (CollectionUtils.isEmpty(partInfoDtoList)) {
            LOG.debug("No payload data file to delete from the filesystem");
            return;
        }


        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        final String domainCode = currentDomain.getCode();


        LOG.debug("There are [{}] payloads on filesystem to delete: [{}] ", partInfoDtoList.size(), partInfoDtoList);
        for (PartInfoDto partInfoDto : partInfoDtoList) {
            final DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpi(partInfoDto.getPayloadSpiIdentifier());
            LOG.debug("Deleting payload [{}] using provider [{}]", partInfoDto.getFileName(), domibusPayloadManagerSpiForCurrentDomain.getIdentifier());
            domibusPayloadManagerSpiForCurrentDomain.deletePayload(domainCode, partInfoDto.getFileName());
        }
    }

    protected void clearDatabasePayloads(final List<PartInfoDto> partInfoDtos) {
        List<PartInfoDto> databasePayloads = getDatabasePayloads(partInfoDtos);
        if (CollectionUtils.isEmpty(databasePayloads)) {
            LOG.debug("No database payloads to clear");
            return;
        }

        List<Long> entityIds = databasePayloads.stream()
                .map(PartInfoDto::getEntityId)
                .collect(Collectors.toList());
        partInfoDao.clearDatabasePayloads(entityIds);
    }

    protected List<PartInfoDto> getDatabasePayloads(final List<PartInfoDto> partInfos) {
        Predicate<PartInfoDto> filenameEmptyPredicate = getFilenameEmptyPredicate();
        return getPayloads(partInfos, filenameEmptyPredicate);
    }

    @Override
    @Transactional
    public List<PartInfoDto> findFileSystemPayloadFilenames(List<Long> userMessageEntityIds) {
        return partInfoDao.findFileSystemPayloadFilenames(userMessageEntityIds);
    }

    @Override
    public boolean scheduleSourceMessagePayloads(List<PartInfo> partInfos) {
        if (CollectionUtils.isEmpty(partInfos)) {
            LOG.debug("SourceMessages does not have any payloads");
            return false;
        }

        long totalPayloadLength = 0;
        for (PartInfo partInfo : partInfos) {
            totalPayloadLength += partInfo.getLength();
        }
        LOG.debug("SourceMessage payloads totalPayloadLength(bytes) [{}]", totalPayloadLength);

        final Long payloadsScheduleThresholdMB = domibusPropertyProvider.getLongProperty(PROPERTY_PAYLOADS_SCHEDULE_THRESHOLD);
        LOG.debug("Using configured payloadsScheduleThresholdMB [{}]", payloadsScheduleThresholdMB);

        final long payloadsScheduleThresholdBytes = payloadsScheduleThresholdMB * BYTES_IN_MB;
        if (totalPayloadLength > payloadsScheduleThresholdBytes) {
            LOG.debug("The SourceMessage payloads will be scheduled for saving");
            return true;
        }
        return false;

    }

    /**
     * Keeps a data handler already set, e.g. the one received from the plugin when the entity is still in the persistence context.
     * The part properties must be loaded before, as they decide if the stored content is decompressed.
     */
    private void loadBinaryIfMissing(PartInfo partInfo) {
        if (partInfo == null) {
            LOG.debug("partInfo is null");
            return;
        }
        if (partInfo.getPayloadDatahandler() != null) {
            LOG.debug("Payload data handler already set for payload [{}]", partInfo.getHref());
            return;
        }
        loadBinaryData(partInfo);
    }

    /**
     * Builds the payload data handler from the stored content, decrypted: gzip if the CompressionType property is present
     * (sent compressed, whatever the compressed flag); the original content for a payload received compressed.
     * The data handler has the MIME type as sent on the wire.
     * The part properties must be loaded before, as they decide both the content and the type.
     */
    @Override
    public void loadBinaryData(PartInfo partInfo) {
        final String payloadManagerSPI = partInfo.getPayloadManagerSPI();
        if (StringUtils.isBlank(payloadManagerSPI)) {
            LOG.debug("No payload SPI provider found for payload [{}]. In case of Split and Join this is normal because the PartInfo instances are updated using a JPA merge and loadBinaryData is called before merge is executed", partInfo.getHref());
            return;
        }

        final DomibusPayloadManagerSpi domibusPayloadManagerSpi = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpi(payloadManagerSPI);

        final boolean arePayloadsStoredInDomibusDatabase = domibusPayloadManagerSpi.arePayloadsStoredInDomibusDatabase();
        if (arePayloadsStoredInDomibusDatabase) {
            LOG.debug("Loading payload [{}] from Domibus database", partInfo.getHref());
            /* Create payload data handler from binaryData (byte[]) */
            byte[] binaryData = partInfo.getBinaryData();
            if (binaryData == null) {
                LOG.debug("Payload binaryData is null for href=[{}]", partInfo.getHref());
                // Don't overwrite existing dataHandler - it may have been set by the plugin
                if (partInfo.getPayloadDatahandler() == null) {
                    LOG.debug("Payload dataHandler is also null - setting to null");
                    partInfo.setPayloadDatahandler(null);
                }
            } else {
                DataSource dataSource = new ByteArrayDataSource(binaryData, partInfo.resolveWireMimeType());
                createPayloadDataHandler(partInfo, dataSource);
            }
            return;
        }

        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        String fileName = partInfo.getFileName();
        LOG.debug("Loading payload [{}] using payload SPI manager [{}]", fileName, payloadManagerSPI);

        DataSource dataSource = new AutoCloseFileDataSource(currentDomain.getCode(), partInfo.getFileName(), partInfo.resolveWireMimeType(), domibusPayloadManagerSpi::readPayload);
        createPayloadDataHandler(partInfo, dataSource);
    }

    private boolean requiresEarlyXmlValidation(PayloadType payloadType) {
        return payloadType == PayloadType.REFERENCE || payloadType == PayloadType.MANUAL_UPLOAD;
    }

    private void validateStoredXmlPayloadForSend(PartInfo partInfo, PayloadType payloadType) {
        if (!requiresEarlyXmlValidation(payloadType) || !fileServiceUtil.isXmlMimeType(partInfo.resolveClearMimeType())) {
            return;
        }

        // Validate the same stored/reloaded representation that the send path will sign.
        loadBinaryData(partInfo);
        if (partInfo.getPayloadDatahandler() == null) {
            throw new DomibusPayloadException(String.format(
                    "Payload [%s] is declared as [%s] but its stored content is not available for XML validation",
                    partInfo.getHref(), partInfo.getMime()));
        }

        try (InputStream payloadStream = getClearPayloadInputStream(partInfo)) {
            XMLStreamReader streamReader = xmlUtil.getXmlInputFactory().createXMLStreamReader(payloadStream);
            try {
                while (streamReader.hasNext()) {
                    streamReader.next();
                }
            } finally {
                streamReader.close();
            }
        } catch (XMLStreamException | IOException e) {
            throw new DomibusPayloadException(String.format(
                    "Payload [%s] is declared as [%s] but content is not well-formed XML",
                    partInfo.getHref(), partInfo.getMime()), e);
        }
    }

    @Override
    public void deleteAllPayloadFromFileSystem(List<DatabasePartition> toDeletePartition) {
        LOG.debug("delete All Payload From partitions [{}] present in the File System", toDeletePartition);

        DomibusPayloadManagerSpi domibusPayloadManagerSpiForCurrentDomain = domibusPayloadManagerSpiProvider.getDomibusPayloadManagerSpiForCurrentDomain();
        if (domibusPayloadManagerSpiForCurrentDomain.arePayloadsStoredInDomibusDatabase()) {
            LOG.info("Payloads are not from file system");
            return;
        }
        Domain currentDomain = domainContextProvider.getCurrentDomain();
        for (DatabasePartition databasePartition : toDeletePartition) {
            String payloadFolder = payloadPersistenceHelper.getPayloadFolder(databasePartition.getHighValue());
            //All payload are saved in a unique folder per hour similar to the partition segregation.
            DeleteFolderResult deleteFolderResult = domibusPayloadManagerSpiForCurrentDomain.deleteFolder(currentDomain.getCode(), payloadFolder);
            if (deleteFolderResult.getResult() == null || deleteFolderResult.getResult() != DeleteFolderResult.Result.OK) {
                LOG.error("Error while deleting folder [{}] for partition [{}]. Failed to delete [{}]/[{}] files",
                        payloadFolder,
                        databasePartition.getPartitionName(),
                        deleteFolderResult.getFailed().size(),
                        deleteFolderResult.getTotal());
                for (String fileFailed : deleteFolderResult.getFailed()) {
                    LOG.debug("File in error [{}]", fileFailed);
                }
            }
        }
    }


    /**
     * For a partition holding messages between 13h and 13h59, the databasePartitionHighValue will be 14h
     * We subtract one, to find the name of the folder: 13.
     *
     * @param databasePartitionHighValue TSID
     * @return folder name associated with the partition (YYYY/MM/dd/HH/)
     */
    @Override
    public String getPayloadFolder(long databasePartitionHighValue) {
        return payloadPersistenceHelper.getPayloadFolder(databasePartitionHighValue);
    }

    @Override
    public String getPayloadFolder(ZonedDateTime currentDate) {
        return payloadPersistenceHelper.getPayloadFolder(currentDate);
    }

    private void createPayloadDataHandler(PartInfo partInfo, DataSource fsDataSource) {
        String href = partInfo.getHref();
        if (partInfo.isEncrypted()) {
            LOG.debug("Using DecryptDataSource for payload [{}]", href);
            final Cipher decryptCipher = getDecryptCipher(partInfo);
            fsDataSource = new DecryptDataSource(fsDataSource, decryptCipher);
        }

        if (isReceivedCompressed(partInfo)) {
            LOG.debug("Setting the decompressing handler on the the payload [{}]", href);
            fsDataSource = new DecompressionDataSource(fsDataSource, partInfo.getMime());
        }

        partInfo.setPayloadDatahandler(new DataHandler(fsDataSource));
    }

    /**
     * A payload received compressed is stored as gzip, with the compressed flag set and the CompressionType property removed.
     * A payload sent compressed keeps the CompressionType property and stays gzip, as it is sent on the wire.
     */
    private boolean isReceivedCompressed(PartInfo partInfo) {
        return BooleanUtils.isTrue(partInfo.getCompressed()) && !partInfo.hasCompressionTypeProperty();
    }

    private Cipher getDecryptCipher(PartInfo partInfo) {
        LOG.debug("Getting decrypt cipher for payload [{}]", partInfo.getHref());
        return payloadEncryptionService.getDecryptCipherForPayload();
    }

    public void validatePayloadSize(LegConfiguration legConfiguration, List<PartInfo> partInfos, boolean async) {
        long total = partInfos.stream().map(PartInfo::getLength).mapToLong(Long::longValue).sum();
        payloadPersistenceHelper.validatePayloadSize(legConfiguration, total, async);
    }

    /**
     * @param userMessage the UserMessage received
     * @throws EbMS3Exception if an attachment with an invalid charset is received
     *                        (not {@link Property#CHARSET} or not matching {@link Property#CHARSET_PATTERN})
     */
    public void checkPartInfoCharset(final UserMessage userMessage, List<PartInfo> partInfoList) throws EbMS3Exception {
        LOG.debug("Checking charset for attachments");
        if (CollectionUtils.isEmpty(partInfoList)) {
            LOG.debug("No partInfo found");
            return;
        }

        for (final PartInfo partInfo : partInfoList) {
            if (CollectionUtils.isEmpty(partInfo.getPartProperties())) {
                continue;
            }
            for (final Property property : partInfo.getPartProperties()) {
                if (Property.CHARSET.equalsIgnoreCase(property.getName()) && !Property.CHARSET_PATTERN.matcher(property.getValue()).matches()) {
                    LOG.businessError(DomibusMessageCode.BUS_MESSAGE_CHARSET_INVALID, property.getValue(), userMessage.getMessageId());
                    throw EbMS3ExceptionBuilder.getInstance()
                            .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                            .message(property.getValue() + " is not a valid Charset")
                            .refToMessageId(userMessage.getMessageId())
                            .mshRole(MSHRole.RECEIVING)
                            .build();
                }
            }
        }
    }

    public void validatePayloadSizeBeforeSchedulingSave(LegConfiguration legConfiguration, List<PartInfo> partInfoList) {
        validatePayloadSize(legConfiguration, partInfoList, true);
        for (PartInfo partInfo : partInfoList) {
            payloadPersistenceHelper.validatePayloadSize(partInfo, false);
        }
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void storePayloadContent(UserMessage userMessage, String cid, InputStream content, String mimeType, PayloadType payloadType) {
        LOG.debug("storePayloadContent entry txActive=[{}], messageEntityId=[{}], cid=[{}]",
            TransactionSynchronizationManager.isActualTransactionActive(),
            userMessage != null ? userMessage.getEntityId() : null,
            cid);
        storePayloadContent(userMessage, cid, new DataSource() {
            @Override
            public InputStream getInputStream() {
                return content;
            }

            @Override
            public OutputStream getOutputStream() throws IOException {
                throw new IOException("Output stream not supported for payload upload data source");
            }

            @Override
            public String getContentType() {
                return mimeType;
            }

            @Override
            public String getName() {
                return "payload";
            }
        }, mimeType, payloadType);
    }

    @Override
    @Transactional
    public void updatePayloadProcessingState(Long messageEntityId, String cid, PayloadType payloadType, PayloadProcessingState processingState, String processingDetail) {
        if (messageEntityId == null || StringUtils.isBlank(cid)) {
            return;
        }
        final PartInfo partInfo = findPartInfo(messageEntityId, cid);
        if (partInfo == null) {
            LOG.warn("Cannot update payload processing state: payload not found for messageEntityId=[{}], cid=[{}]", messageEntityId, cid);
            return;
        }

        PayloadProcessingSupport.apply(partInfo, payloadType, processingState, processingDetail);
        boolean updated = partInfoDao.updatePayloadStorageFields(partInfo);
        if (!updated) {
            LOG.warn("Could not persist payload processing state for partInfoEntityId=[{}], messageEntityId=[{}], cid=[{}]",
                    partInfo.getEntityId(), messageEntityId, cid);
        }
    }

    private void storePayloadContent(UserMessage userMessage, String cid, DataSource dataSource, String mimeType, PayloadType payloadType) {
        Long messageEntityId = userMessage.getEntityId();
        LOG.debug("Storing payload content for messageEntityId=[{}], cid=[{}], payloadType=[{}]", messageEntityId, cid, payloadType);

        // Find the PartInfo
        final PartInfo partInfo = findPartInfo(messageEntityId, cid);
        if (partInfo == null) {
            throw new DomibusPayloadException("Payload with contentId [" + cid + "] not found for message [" + messageEntityId + "]");
        }
        PayloadProcessingSupport.apply(partInfo, payloadType, PayloadProcessingState.IN_PROGRESS);

        // Declare variables before try block so they're available in catch
        LegConfiguration legConfiguration = null;
        String backendName = null;
        UserMessageLog userMessageLog = null;

        try {
            // Create DataHandler with content
            final DataHandler dataHandler = new DataHandler(dataSource);
            partInfo.setPayloadDatahandler(dataHandler);
            if (StringUtils.isNotBlank(mimeType)) {
                partInfo.setMime(mimeType);
            }

            // Get LegConfiguration and backend name
            userMessageLog = userMessageLogDao.findByEntityId(userMessage.getEntityId());
            if (userMessageLog == null) {
                throw new MessageNotFoundException(messageEntityId);
            }
            final MessageExchangeConfiguration exchangeConfig = pModeProvider.findUserMessageExchangeContext(
                    userMessage, userMessageLog.getMshRole().getRole(), userMessageLog.getProcessingType());
            legConfiguration = pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg());
                backendName = userMessageLogService.getBackendNameForMessage(messageEntityId);

            // Apply payload profile from PMode - sets maxSize and validates profile constraints
            // This must happen BEFORE storage so validatePayloadSize() can check the limit
            try {
                applyPayloadProfileFromPMode(userMessage, cid, partInfo, legConfiguration);
            } catch (EbMS3Exception | DomibusPayloadException e) {
                LOG.error("Payload profile validation failed for messageEntityId=[{}], cid=[{}]: {}", messageEntityId, cid, e.getMessage(), e);
                throw new DomibusPayloadException("Payload profile validation failed: " + e.getMessage(), e);
            }

            // Call native Domibus flow
            eu.domibus.common.PayloadType pluginPayloadType = eu.domibus.common.PayloadType.valueOf(payloadType.name());
                LOG.debug("Before payloadPersistence.storeOutgoingPayload txActive=[{}], messageEntityId=[{}], cid=[{}]",
                    TransactionSynchronizationManager.isActualTransactionActive(),
                    messageEntityId,
                    cid);
            payloadPersistence.storeOutgoingPayload(partInfo, userMessage, legConfiguration, backendName, pluginPayloadType);
            logPayloadCompression(partInfo);
            alignSenderOriginalMime(partInfo, userMessageLog);
            validateStoredXmlPayloadForSend(partInfo, payloadType);

            PayloadProcessingSupport.apply(partInfo, payloadType, PayloadProcessingState.COMPLETED);

            boolean payloadStorageMetadataUpdated;
            try {
                payloadStorageMetadataUpdated = partInfoDao.updatePayloadStorageFields(partInfo);
            } catch (RuntimeException exception) {
                throw payloadStorageExceptionMapper.map(partInfo, exception);
            }
            if (!payloadStorageMetadataUpdated) {
                throw new DomibusPayloadException("Failed to persist payload storage metadata for partInfoEntityId [" + partInfo.getEntityId() + "]");
            }

            LOG.debug("Successfully stored payload content using native Domibus flow: length=[{}], encrypted=[{}]",
                    partInfo.getLength(), partInfo.getEncrypted());

            // Send PayloadProcessedEvent for MANUAL_UPLOAD and REFERENCE
            // For INLINE payloads, notification was already sent by PayloadPersistenceImpl
            if (payloadType == PayloadType.MANUAL_UPLOAD || payloadType == PayloadType.REFERENCE) {
                boolean asyncNotif = legConfiguration != null && BooleanUtils.toBoolean(legConfiguration.isAsyncNotification());
                backendNotificationService.notifyPayloadProcessed(userMessage, null, partInfo, backendName, asyncNotif, payloadType);
                LOG.debug("Sent PayloadProcessedEvent for {} after DB commit", payloadType);
            }

        } catch (DomibusPayloadException | MessageNotFoundException e) {
            handleStorePayloadFailure(userMessage, partInfo, payloadType, userMessageLog, legConfiguration, messageEntityId, cid, e);
            throw e;
        } catch (EbMS3Exception | IOException e) {
            String businessErrorMessage = handleStorePayloadFailure(userMessage, partInfo, payloadType, userMessageLog, legConfiguration, messageEntityId, cid, e);
            throw new DomibusPayloadException(buildStorePayloadExceptionMessage(e, businessErrorMessage), e);
        } catch (RuntimeException e) {
            String businessErrorMessage = handleStorePayloadFailure(userMessage, partInfo, payloadType, userMessageLog, legConfiguration, messageEntityId, cid, e);
            throw new DomibusPayloadException(buildStorePayloadExceptionMessage(e, businessErrorMessage), e);
        }
    }

    /**
     * Same business log as for the payloads submitted inline, for the uploaded payloads.
     */
    private void logPayloadCompression(PartInfo partInfo) {
        if (partInfo.hasCompressionTypeProperty()) {
            LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_COMPRESSION, partInfo.getHref());
        } else {
            LOG.businessInfo(DomibusMessageCode.BUS_MESSAGE_PAYLOAD_NO_COMPRESSION, partInfo.getHref());
        }
    }

    /**
     * Sets the original MIME type of a sent payload, as for the payloads submitted inline.
     * The type sent on the wire (application/gzip for a compressed payload) is computed when the message is sent.
     */
    private void alignSenderOriginalMime(PartInfo partInfo, UserMessageLog userMessageLog) {
        if (!isSending(userMessageLog)) {
            LOG.debug("Skipping sender original MIME alignment for payload [{}]: message role is not SENDING", partInfo.getHref());
            return;
        }

        String originalMime = resolveSenderOriginalMime(partInfo);
        if (StringUtils.isNotBlank(originalMime)) {
            LOG.debug("Aligning sender original MIME for payload [{}] to [{}]", partInfo.getHref(), originalMime);
            partInfo.setMime(originalMime);
            return;
        }

        LOG.debug("Skipping sender original MIME alignment for payload [{}]: no original MIME could be resolved", partInfo.getHref());
    }

    private boolean isSending(UserMessageLog userMessageLog) {
        return userMessageLog != null
                && userMessageLog.getMshRole() != null
                && userMessageLog.getMshRole().getRole() == MSHRole.SENDING;
    }

    /**
     * Returns the MimeType property; without it, the type of the data handler or the current mime field.
     */
    private String resolveSenderOriginalMime(PartInfo partInfo) {
        String mimeProperty = partInfo.getMimeProperty();
        if (StringUtils.isNotBlank(mimeProperty)) {
            LOG.debug("Resolved sender original MIME for payload [{}] from MimeType property [{}]", partInfo.getHref(), mimeProperty);
            return mimeProperty;
        }
        return resolveDataHandlerMime(partInfo);
    }

    private String resolveDataHandlerMime(PartInfo partInfo) {
        if (partInfo.getPayloadDatahandler() == null) {
            LOG.debug("Keeping current MIME [{}] for payload [{}]: payloadDatahandler is missing", partInfo.getMime(), partInfo.getHref());
            return partInfo.getMime();
        }

        try {
            String contentType = partInfo.getPayloadDatahandler().getContentType();
            if (StringUtils.isNotBlank(contentType)) {
                LOG.debug("Resolved sender original MIME for payload [{}] from DataHandler content type [{}]", partInfo.getHref(), contentType);
                return contentType;
            }
            LOG.debug("DataHandler content type is blank for payload [{}]; keeping current MIME", partInfo.getHref());
        } catch (RuntimeException exception) {
            LOG.debug("Could not resolve the MIME type from the data handler of payload [{}]", partInfo.getHref(), exception);
        }

        LOG.debug("Falling back to current PartInfo MIME [{}] for payload [{}]", partInfo.getMime(), partInfo.getHref());
        return partInfo.getMime();
    }

    private String handleStorePayloadFailure(UserMessage userMessage,
                                             PartInfo partInfo,
                                             PayloadType payloadType,
                                             UserMessageLog userMessageLog,
                                             LegConfiguration legConfiguration,
                                             Long messageEntityId,
                                             String cid,
                                             Exception exception) {
        String businessErrorMessage = payloadFailureMessageResolver.toBusinessMessage(exception);
        LOG.error("Failed to store payload content for messageEntityId=[{}], cid=[{}]: {}",
                messageEntityId, cid, exception.getMessage(), exception);

        boolean skipFailureTransition = applyFailedStateWithGuard(partInfo, payloadType, messageEntityId, cid, businessErrorMessage);
        if (!skipFailureTransition) {
            createPayloadFailureEvidence(userMessage, userMessageLog, legConfiguration, payloadType, messageEntityId, cid, businessErrorMessage);
        }
        return businessErrorMessage;
    }

    private String buildStorePayloadExceptionMessage(Exception exception, String businessErrorMessage) {
        if (StringUtils.isNotBlank(businessErrorMessage)) {
            return businessErrorMessage;
        }

        return "Failed to store payload content: " + exception.getMessage();
    }

    private boolean applyFailedStateWithGuard(PartInfo partInfo,
                                              PayloadType payloadType,
                                              Long messageEntityId,
                                              String cid,
                                              String errorMessage) {
        PayloadProcessingSupport.apply(partInfo, payloadType, PayloadProcessingState.FAILED, errorMessage);
        PartInfoDao.PayloadStorageUpdateOutcome updateOutcome = partInfoDao.updatePayloadStorageFieldsWithSucceededGuard(partInfo);
        if (updateOutcome == PartInfoDao.PayloadStorageUpdateOutcome.SKIPPED_ALREADY_SUCCEEDED) {
            LOG.warn("Skipping FAILED transition for concurrent upload loser: messageEntityId=[{}], cid=[{}]", messageEntityId, cid);
            return true;
        }

        if (updateOutcome == PartInfoDao.PayloadStorageUpdateOutcome.NOT_FOUND) {
            throw new DomibusPayloadException("Failed to update payload state for partInfoEntityId [" + partInfo.getEntityId() + "]");
        }

        return false;
    }

    private void createPayloadFailureEvidence(UserMessage userMessage,
                                              UserMessageLog userMessageLog,
                                              LegConfiguration legConfiguration,
                                              PayloadType payloadType,
                                              Long messageEntityId,
                                              String cid,
                                              String errorMessage) {
        try {
            if (userMessageLog == null) {
                return;
            }

            String operation = payloadType == PayloadType.REFERENCE ? "download" : "upload";
            String errorDetail = String.format("Failed to %s attachment [contentId=%s]: %s", operation, cid, errorMessage);
            errorLogService.createErrorLog(userMessage.getMessageId(), ErrorCode.EBMS_0004, errorDetail,
                    userMessageLog.getMshRole().getRole(), userMessage);

            boolean asyncNotif = legConfiguration != null && BooleanUtils.toBoolean(legConfiguration.isAsyncNotification());
            partInfoNotificationHelper.sendPayloadProcessingFailedEvent(userMessage, cid, payloadType, userMessageLog.getBackend(), errorMessage, asyncNotif);
        } catch (RuntimeException ex) {
            LOG.warn("Failed to create error log entry for payloadType=[{}] failure of messageEntityId=[{}], cid=[{}]: {}",
                    payloadType, messageEntityId, cid, ex.getMessage(), ex);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean areAllPayloadsUploaded(Long messageEntityId) {
        long missingPayloadCount = partInfoDao.countMissingContentByUserMessageEntityId(messageEntityId);
        if (missingPayloadCount > 0) {
            LOG.debug("Message [{}] has [{}] payload(s) with missing content", messageEntityId, missingPayloadCount);
            return false;
        }

        LOG.debug("All payloads for message [{}] have content metadata", messageEntityId);
        return true;
    }

    @Override
    public boolean hasMissingContent(PartInfo partInfo) {
        if (partInfo == null) {
            return false;
        }
        return partInfo.getProcessingState() != PayloadProcessingState.COMPLETED;
    }

    @Override
    public InputStream getClearPayloadInputStream(PartInfo partInfo) {
        final DataHandler payloadDatahandler = partInfo.getPayloadDatahandler();
        if (payloadDatahandler == null) {
            throw new DomibusPayloadException("Payload content is not available for payload [" + partInfo.getHref() + "]");
        }
        try {
            return toClearInputStream(partInfo, payloadDatahandler.getInputStream());
        } catch (IOException e) {
            throw new DomibusPayloadException("Could not read the content of payload [" + partInfo.getHref() + "]", e);
        }
    }

    @Override
    public String getClearMimeType(PartInfo partInfo) {
        return partInfo.resolveClearMimeType();
    }

    private InputStream toClearInputStream(PartInfo partInfo, InputStream storedInputStream) throws IOException {
        if (!partInfo.hasCompressionTypeProperty()) {
            return storedInputStream;
        }
        LOG.debug("Decompressing payload [{}], sent compressed on the wire", partInfo.getHref());
        try {
            return new GZIPInputStream(storedInputStream);
        } catch (IOException e) {
            IOUtils.closeQuietly(storedInputStream);
            throw e;
        }
    }

    /**
     * Apply payload profile constraints from PMode configuration to partInfo.
     * This sets maxSize on partInfo so that subsequent storage can validate the size.
     * Must be called BEFORE storing the payload.
     */
    private void applyPayloadProfileFromPMode(UserMessage userMessage, String cid, PartInfo partInfo, LegConfiguration legConfiguration) throws EbMS3Exception {
        Long messageEntityId = userMessage.getEntityId();
        LOG.debug("Applying payload profile from PMode: messageEntityId=[{}], cid=[{}]", messageEntityId, cid);

        try {
            if (legConfiguration == null) {
                throw new DomibusPayloadException("Leg configuration is missing for message [" + messageEntityId + "] and payload [" + cid + "]");
            }

            // Validate payload profile against the full message payload set so required
            // payloads already present on the message are not treated as missing.
            List<PartInfo> messagePartInfos = findPartInfo(userMessage);
            backendMessageValidator.validatePayloadProfile(userMessage, messagePartInfos, legConfiguration);

            // Run SPI validation only for the newly available payload
            userMessageValidatorSpiService.validate(userMessage, Collections.singletonList(partInfo));

            LOG.debug("Payload profile applied: cid=[{}], maxSize set to [{}]",
                    cid, partInfo.getMaxSize());
        } catch (EbMS3Exception e) {
            LOG.error("Payload profile validation failed: cid=[{}]", cid, e);
            throw e;
        } catch (RuntimeException e) {
            throw new DomibusPayloadException("Validation failed: " + e.getMessage(), e);
        }
    }

}
