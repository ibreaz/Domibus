package eu.domibus.plugin.fs.worker;

import eu.domibus.plugin.fs.FSFileNameHelper;
import eu.domibus.plugin.fs.FSFilesManager;
import eu.domibus.plugin.fs.exception.FSSetUpException;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.apache.commons.vfs2.FileObject;
import org.apache.commons.vfs2.FileSystemException;
import org.apache.commons.vfs2.FileSystemManager;
import org.apache.commons.vfs2.VFS;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.util.function.BooleanSupplier;

import static eu.domibus.plugin.fs.FSFileNameHelper.LOCK_SUFFIX;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class FSPurgeLocksServiceTest {

    @InjectMocks
    private FSPurgeLocksService instance;

    @Mock
    private FSDomainService fsMultiTenancyService;

    @Mock
    private FSFilesManager fsFilesManager;

    @Mock
    private FSFileNameHelper fsFileNameHelper;

    @Mock
    private FSPluginProperties fsPluginProperties;

    private FileObject rootDir;
    private FileObject outFolder;
    private FileObject lockFile1;
    private final String dataFileName1 = "invoice.pdf";
    private final String lockFileName1 = "invoice.pdf" + LOCK_SUFFIX;

    @BeforeEach
    public void setUp() throws IOException {
        String location = "ram:///FSPurgeLocksServiceTest";

        FileSystemManager fsManager = VFS.getManager();
        rootDir = fsManager.resolveFile(location);
        rootDir.createFolder();

        outFolder = rootDir.resolveFile(FSFilesManager.OUTGOING_FOLDER);
        outFolder.createFolder();

        lockFile1 = outFolder.resolveFile(lockFileName1);
        lockFile1.createFile();
    }

    @AfterEach
public void tearDown() throws FileSystemException {
        rootDir.close();
        outFolder.close();
    }

    @Test
    public void testPurge() {
        String domain = "DOMAIN1";
        BooleanSupplier shouldStop = () -> false;
        when(fsMultiTenancyService.getFSPluginDomain()).thenReturn(domain);

        instance.purge(shouldStop);
        verify(instance).purgeForDomain("DOMAIN1", shouldStop);
    }

    @Test
    public void testPurgeForDomain_OldAndOrphan() throws FileSystemException, FSSetUpException {
        Integer expiredLimit = 600;
        String domain = FSSendMessagesService.DEFAULT_DOMAIN;
        BooleanSupplier shouldStop = () -> false;
        when(fsPluginProperties.getLocksPurgeExpired(domain)).thenReturn(expiredLimit);
        when(fsFilesManager.setUpFileSystem(domain)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outFolder);
        when(fsFileNameHelper.isLockFile(lockFileName1)).thenReturn(true);
        when(fsFilesManager.isFileOlderThan(lockFile1, expiredLimit)).thenReturn(true);
        when(fsFileNameHelper.stripLockSuffix(outFolder.getName().getRelativeName(lockFile1.getName()))).thenReturn(dataFileName1);
        when(fsFilesManager.fileExists(outFolder, dataFileName1)).thenReturn(false);

        instance.purgeForDomain(domain, shouldStop);
        verify(fsFilesManager).deleteFile(lockFile1);
    }

    @Test
    public void testPurgeForDomain_OldAndNotOrphan() throws FileSystemException, FSSetUpException {
        Integer expiredLimit = 600;
        String domain = FSSendMessagesService.DEFAULT_DOMAIN;
        BooleanSupplier shouldStop = () -> false;
        when(fsPluginProperties.getLocksPurgeExpired(domain)).thenReturn(expiredLimit);
        when(fsFilesManager.setUpFileSystem(domain)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outFolder);
        when(fsFileNameHelper.isLockFile(lockFileName1)).thenReturn(true);
        when(fsFilesManager.isFileOlderThan(lockFile1, expiredLimit)).thenReturn(true);
        when(fsFileNameHelper.stripLockSuffix(outFolder.getName().getRelativeName(lockFile1.getName()))).thenReturn(dataFileName1);
        when(fsFilesManager.fileExists(outFolder, dataFileName1)).thenReturn(true);

        instance.purgeForDomain(domain, shouldStop);
        verify(fsFilesManager, never()).deleteFile(lockFile1);
    }

    @Test
    public void testPurgeForDomain_NotOld() throws FileSystemException, FSSetUpException {
        Integer expiredLimit = 600;
        String domain = FSSendMessagesService.DEFAULT_DOMAIN;
        BooleanSupplier shouldStop = () -> false;
        when(fsPluginProperties.getLocksPurgeExpired(domain)).thenReturn(expiredLimit);
        when(fsFilesManager.setUpFileSystem(domain)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outFolder);
        when(fsFileNameHelper.isLockFile(lockFileName1)).thenReturn(true);
        when(fsFilesManager.isFileOlderThan(lockFile1, expiredLimit)).thenReturn(false);

        instance.purgeForDomain(domain, shouldStop);
        verify(fsFilesManager, never()).deleteFile(lockFile1);
        verify(fsFileNameHelper, never()).stripLockSuffix(outFolder.getName().getRelativeName(lockFile1.getName()));
        verify(fsFilesManager, never()).fileExists(outFolder, dataFileName1);
    }

    @Test
    public void testPurgeForDomain_NotLock() throws FileSystemException, FSSetUpException {
        Integer expiredLimit = 600;
        String domain = FSSendMessagesService.DEFAULT_DOMAIN;
        BooleanSupplier shouldStop = () -> false;
        when(fsPluginProperties.getLocksPurgeExpired(domain)).thenReturn(expiredLimit);
        when(fsFilesManager.setUpFileSystem(domain)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outFolder);
        when(fsFileNameHelper.isLockFile(lockFileName1)).thenReturn(false);

        instance.purgeForDomain(domain, shouldStop);
        verify(fsFilesManager, never()).isFileOlderThan(lockFile1, expiredLimit);
        verify(fsFilesManager, never()).deleteFile(lockFile1);
        verify(fsFileNameHelper, never()).stripLockSuffix(outFolder.getName().getRelativeName(lockFile1.getName()));
        verify(fsFilesManager, never()).fileExists(outFolder, dataFileName1);
    }

    @Test
    public void testPurgeForDOmain_Domain1_BadConfiguration() throws FileSystemException, FSSetUpException {
        BooleanSupplier shouldStop = () -> false;
        when(fsPluginProperties.getLocksPurgeExpired("DOMAIN1")).thenReturn(100);
        when(fsFilesManager.setUpFileSystem("DOMAIN1")).thenThrow(new FSSetUpException("Test-forced exception"));

        instance.purgeForDomain("DOMAIN1", shouldStop);
        verify(fsFilesManager, atMost(0)).deleteFile(any());
    }

}
