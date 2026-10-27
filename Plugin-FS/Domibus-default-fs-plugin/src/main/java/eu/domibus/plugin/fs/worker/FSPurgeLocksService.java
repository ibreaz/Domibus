package eu.domibus.plugin.fs.worker;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.fs.FSFileNameHelper;
import eu.domibus.plugin.fs.FSFilesManager;
import eu.domibus.plugin.fs.exception.FSSetUpException;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.apache.commons.vfs2.FileObject;
import org.apache.commons.vfs2.FileSystemException;
import org.springframework.stereotype.Service;

import java.util.function.BooleanSupplier;

/**
 * Service responsible for the purge of orphan/zombie lock files
 *
 * @author Ion Perpegel
 * @since 4.2
 */
@Service
public class FSPurgeLocksService {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(FSPurgeLocksService.class);

    private final FSDomainService fsDomainService;

    private final FSFilesManager fsFilesManager;

    private final FSFileNameHelper fsFileNameHelper;

    private final FSPluginProperties fsPluginProperties;

    public FSPurgeLocksService(FSDomainService fsDomainService, FSFilesManager fsFilesManager, FSFileNameHelper fsFileNameHelper, FSPluginProperties fsPluginProperties) {
        this.fsDomainService = fsDomainService;
        this.fsFilesManager = fsFilesManager;
        this.fsFileNameHelper = fsFileNameHelper;
        this.fsPluginProperties = fsPluginProperties;
    }

    public void purge(BooleanSupplier shouldStop) {
        LOG.debug("Purging orphan lock files....");

        final String domain = fsDomainService.getFSPluginDomain();

        purgeForDomain(domain, shouldStop);
    }

    protected void purgeForDomain(String domain, BooleanSupplier shouldStop) {
        Integer expirationLimit = fsPluginProperties.getLocksPurgeExpired(domain);
        if (expirationLimit == 0) {
            LOG.debug("Exiting purge lock files for domain [{}] as the expiration limit is set to 0.", domain);
            return;
        }

        if (shouldStop != null && shouldStop.getAsBoolean()) {
            LOG.info("Skipping lock file discovery for domain [{}] because the scheduler is stopping", domain);
            return;
        }

        FileObject[] files = null;
        try (FileObject rootDir = fsFilesManager.setUpFileSystem(domain);
             FileObject targetFolder = fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)) {
            files = fsFilesManager.findAllDescendantFiles(targetFolder);
            LOG.trace("Found [{}] files: [{}]", files.length, files);

            for (FileObject lockFile : files) {
                if (shouldStop != null && shouldStop.getAsBoolean()) {
                    LOG.info("Stopping lock file purge for domain [{}]", domain);
                    break;
                }
                // Age inspection can perform remote I/O; keep it inside the stoppable per-file operation.
                boolean lockFileName = fsFileNameHelper.isLockFile(lockFile.getName().getBaseName());
                if (!lockFileName || !fsFilesManager.isFileOlderThan(lockFile, expirationLimit)) {
                    continue;
                }

                String dataFileName = fsFileNameHelper.stripLockSuffix(targetFolder.getName().getRelativeName(lockFile.getName()));
                if (!fsFilesManager.fileExists(targetFolder, dataFileName)) {
                    LOG.debug("File [{}] does not exists so delete the corresponding lock file.", dataFileName);
                    fsFilesManager.deleteFile(lockFile);
                }
            }
        } catch (FileSystemException ex) {
            LOG.error("Error purging orphan lock files", ex);
        } catch (FSSetUpException ex) {
            LOG.error("Error setting up folders for domain [{}]", domain, ex);
        } finally {
            if (files != null) {
                fsFilesManager.closeAll(files);
            }
        }
    }
}
