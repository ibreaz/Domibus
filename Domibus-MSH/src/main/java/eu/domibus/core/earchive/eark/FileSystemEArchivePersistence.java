package eu.domibus.core.earchive.eark;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.api.earchive.DomibusEArchiveException;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.core.earchive.BatchEArchiveDTO;
import eu.domibus.core.earchive.EArchiveBatchUserMessage;
import eu.domibus.core.earchive.storage.EArchiveFileStorageProvider;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.core.property.DomibusVersionService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.codec.binary.Hex;
import org.apache.commons.io.FileUtils;
import org.roda_project.commons_ip.utils.IPException;
import org.roda_project.commons_ip2.model.IPConstants;
import org.roda_project.commons_ip2.model.MetsWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.codahale.metrics.MetricRegistry.name;

/**
 * @author François Gautier
 * @since 5.0
 */
@Service
public class FileSystemEArchivePersistence implements EArchivePersistence {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(FileSystemEArchivePersistence.class);
    public static final String BATCH_JSON = "batch.json";
    public static final String FOLDER_REPRESENTATION_1 = IPConstants.REPRESENTATIONS_FOLDER + "representation1" + IPConstants.ZIP_PATH_SEPARATOR;
    public static final String FOLDER_REPRESENTATION_1_NEW = IPConstants.REPRESENTATIONS_FOLDER + "representation1";
    public static final String BATCH_JSON_PATH = FOLDER_REPRESENTATION_1 + IPConstants.DATA_FOLDER + BATCH_JSON;

    protected final EArchiveFileStorageProvider storageProvider;

    protected final DomibusVersionService domibusVersionService;

    private final EArchivingFileService eArchivingFileService;

    private final EARKSIPFileService eArkSipBuilderService;

    @Autowired
    private MetricRegistry metricRegistry;


    public FileSystemEArchivePersistence(EArchiveFileStorageProvider storageProvider,
                                         DomibusVersionService domibusVersionService,
                                         EArchivingFileService eArchivingFileService,
                                         EARKSIPFileService earksipFileService) {
        this.storageProvider = storageProvider;
        this.domibusVersionService = domibusVersionService;
        this.eArchivingFileService = eArchivingFileService;
        this.eArkSipBuilderService = earksipFileService;
    }

    @Override
    @Timer(clazz = FileSystemEArchivePersistence.class, value = "earchive2_createEArkSipStructure")
    @Counter(clazz = FileSystemEArchivePersistence.class, value = "earchive2_createEArkSipStructure")
    public DomibusEARKSIPResult createEArkSipStructure(BatchEArchiveDTO batchEArchiveDTO, List<EArchiveBatchUserMessage> userMessageEntityIds, Date messageStartDate, Date messageEndDate) {
        String batchId = batchEArchiveDTO.getBatchId();
        LOG.info("Create earchive structure for batchId [{}] with [{}] messages", batchId, userMessageEntityIds.size());
        try {
            Path batchDirectory = metricRegistry.timer(name("createEArkSipStructure", "batchDirectory", "timer")).time(
                () -> Paths.get(storageProvider.getCurrentStorage().getStorageDirectory().getAbsolutePath(), batchId)
            );
            metricRegistry.timer(name("createEArkSipStructure", "createParentDirectories", "timer")).time(
                    () -> {
                        FileUtils.forceMkdir(batchDirectory.toFile());
                        return null;
                    }
            );

            MetsWrapper mainMETSWrapper = metricRegistry.timer(name("createEArkSipStructure", "getMetsWrapper", "timer")).time(
                    () -> eArkSipBuilderService.getMetsWrapper(
                            domibusVersionService.getArtifactName(),
                            domibusVersionService.getDisplayVersion(),
                            batchId)
            );

            metricRegistry.timer(name("createEArkSipStructure", "addRepresentation1", "timer")).time(
                    () -> addRepresentation1(userMessageEntityIds, batchDirectory, mainMETSWrapper)
            );

            Path path = metricRegistry.timer(name("createEArkSipStructure", "addMetsFileToFolder", "timer")).time(
                    () -> eArkSipBuilderService.addMetsFileToFolder(batchDirectory, mainMETSWrapper)
            );
            String checksum = metricRegistry.timer(name("createEArkSipStructure", "getChecksum", "timer")).time(
                    () -> eArkSipBuilderService.getChecksum(path)
            );
            batchEArchiveDTO.setManifestChecksum(checksum);
            metricRegistry.timer(name("createEArkSipStructure", "createBatchJson", "timer")).time(
                    () -> {
                        if (messageStartDate != null && messageEndDate != null) {
                            batchEArchiveDTO.setMessageStartDate(DateTimeFormatter.ISO_DATE_TIME.format(messageStartDate.toInstant().atZone(ZoneOffset.UTC)));
                            batchEArchiveDTO.setMessageEndDate(DateTimeFormatter.ISO_DATE_TIME.format(messageEndDate.toInstant().atZone(ZoneOffset.UTC)));
                        }
                        createBatchJson(batchEArchiveDTO, batchDirectory);
                    }
            );

            return new DomibusEARKSIPResult(batchDirectory, checksum);
        } catch (IPException | IOException e) {
            throw new DomibusEArchiveException("Could not create eArchiving structure for batch [" + batchEArchiveDTO + "]", e);
        } catch (DomibusEArchiveException e) {
            throw e;
        }
        catch (Exception e) {
            throw new DomibusEArchiveException("Could not create eArchiving structure for batch [" + batchEArchiveDTO + "] - unexpected failure", e);       //should never happen
        }
    }


    private void createBatchJson(BatchEArchiveDTO batchEArchiveDTO, Path batchDirectory) {
        try (InputStream inputStream = eArchivingFileService.getBatchFileJson(batchEArchiveDTO)) {
            Path path = Paths.get(batchDirectory.toFile().getAbsolutePath(), BATCH_JSON_PATH);
            eArkSipBuilderService.createDataFile(path, inputStream);
        } catch (IOException e) {
            throw new DomibusEArchiveException("Could not write the file " + BATCH_JSON);
        }

    }

    protected void addRepresentation1(List<EArchiveBatchUserMessage> userMessageEntityIds, Path batchDirectory, MetsWrapper mainMETSWrapper) {
        metricRegistry.timer(name("addRepresentation1", "addBatchJsonToMETS", "timer")).time(
                () -> eArkSipBuilderService.addBatchJsonToMETS(mainMETSWrapper, BATCH_JSON_PATH)
        );

        metricRegistry.timer(name("addRepresentation1", "loop", "timer")).time(
                () -> {
                    for (EArchiveBatchUserMessage eArchiveBatchUserMessage : userMessageEntityIds) {
                        LOG.debug("Add messageId [{}]", eArchiveBatchUserMessage.getMessageId());
                        metricRegistry.timer(name("addRepresentation1", "addUserMessage", "timer")).time(
                                () -> addUserMessage(eArchiveBatchUserMessage, batchDirectory, mainMETSWrapper)
                        );
                    }
                }
        );
    }

    private void addUserMessage(EArchiveBatchUserMessage messageId, Path batchDirectory, MetsWrapper mainMETSWrapper) {
        try {
            Map<String, ArchivingFileDTO> archivingFile = metricRegistry.timer(name("addUserMessage", "getArchivingFiles", "timer")).time(
                    () -> eArchivingFileService.getArchivingFiles(messageId.getUserMessageEntityId())
            );

            for (Map.Entry<String, ArchivingFileDTO> file : archivingFile.entrySet()) {
                LOG.trace("Process file [{}]", file.getKey());
                String relativePathToMessageFolder = IPConstants.DATA_FOLDER + messageId.getMessageId() + IPConstants.ZIP_PATH_SEPARATOR + file.getKey();

                final String dirKey = "dir";
                final String pathKey = "path";
                Map<String, Path> pathMap = metricRegistry.timer(name("addUserMessage", "getPath", "timer")).time(
                        () -> {
                            Path dir = Paths.get(batchDirectory.toFile().getAbsolutePath(), "representations", "representation1", "data", messageId.getMessageId());
                            Path path =  Paths.get(dir.toFile().getAbsolutePath(), file.getKey());
                            Map<String, Path> map = new HashMap<>(2);
                            map.put(dirKey, dir);
                            map.put(pathKey, path);
                            return map;
                        }
                );
                Path dir = pathMap.get(dirKey);
                Path path =  pathMap.get(pathKey);
                ArchivingFileDTO archivingFileDTO = metricRegistry.timer(name("addUserMessage", "createDataFile", "timer")).time(
                        () -> {
                            ArchivingFileDTO dto = file.getValue();
                            dto.setPath(path);
                            MessageDigest instance = getMessageDigest();
                            try (InputStream inputStream = dto.getInputStream();
                                 InputStream digestInputStream = new DigestInputStream(inputStream, instance)) {
                                eArkSipBuilderService.createDataFile(path, digestInputStream);
                            } catch (IOException e) {
                                throw new DomibusEArchiveException("Could not createDataFile on dir [" + dir + "] and file [" + dto + "]", e);
                            }
                            return dto;
                        }
                );

                metricRegistry.timer(name("addUserMessage", "addDataFileInfoToMETS", "timer")).time(
                        () -> eArkSipBuilderService.addDataFileInfoToMETS(mainMETSWrapper, relativePathToMessageFolder, archivingFileDTO)
                );
            }
        } catch (DomibusEArchiveException e){
            throw e;
        }
        catch (Exception e) {
            throw new DomibusEArchiveException("Could not create eArchiving structure for message id [" + messageId.getUserMessageEntityId() + "] - unexpected failure", e);    //should never happen
        }
    }

    private static MessageDigest getMessageDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new DomibusEArchiveException(DomibusCoreErrorCode.DOM_001, "SHA-256 should be supported");
        }
    }

}
