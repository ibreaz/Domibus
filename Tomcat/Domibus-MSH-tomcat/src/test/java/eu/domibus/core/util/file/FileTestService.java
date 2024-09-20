package eu.domibus.core.util.file;

import eu.domibus.api.util.FileServiceUtil;
import eu.domibus.core.util.TsidUtilImplIT;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * This service is used to test the 3 TransactionListener
 * {@link CreateFileTransactionListener}
 * {@link DeleteFileTransactionListener}
 * {@link ModifyFileTransactionListener}
 *
 * @author François Gautier
 * @since 5.2
 *
 */
@Service
public class FileTestService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TsidUtilImplIT.class);

    @Autowired
    private FileServiceUtil fileServiceUtil;

    @Transactional
    public void deleteFileSuccessfully(File fileToDelete) {
        delete(fileToDelete);
    }

    @Transactional
    public void deleteFileRollBacked(File fileToDelete) {
        delete(fileToDelete);
        throw new DomibusFileException("Throwing an exception to see the fileToDelete is still present.", null);
    }

    @Transactional
    public void createFileSuccessfully(File file) throws IOException {
        create(file);
    }

    @Transactional
    public void createFileRollBacked(File file) throws IOException {
        create(file);
        throw new DomibusFileException("Throwing an exception to see the fileToCreate is not present.", null);
    }

    @Transactional
    public void modifyFileSuccessfully(File oldFile, String newFileContent) throws IOException {
        modify(oldFile, newFileContent);
    }

    @Transactional
    public void modifyFileRollBacked(File oldFile, String newFileContent) throws IOException {
        modify(oldFile, newFileContent);
        throw new DomibusFileException("Throwing an exception to see the oldFile is not modified.", null);
    }

    private void delete(File fileToDelete) {
        fileServiceUtil.attachFileDeletionToTransaction(fileToDelete);

        if (!fileToDelete.delete()) {
            LOG.error("Could not delete file: [{}]", fileToDelete);
        }
    }

    private void create(File file) throws IOException {
        Path path = Files.createFile(file.toPath());
        fileServiceUtil.attachFileCreationToTransaction(path.toFile());
    }

    private void modify(File oldFile, String newFileContent) throws IOException {
        fileServiceUtil.attachFileModificationToTransaction(oldFile);
        Files.write(oldFile.toPath(), newFileContent.getBytes(StandardCharsets.UTF_8));
    }

}
