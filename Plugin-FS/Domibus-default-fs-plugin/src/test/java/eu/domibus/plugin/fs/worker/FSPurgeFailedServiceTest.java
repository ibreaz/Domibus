package eu.domibus.plugin.fs.worker;

import eu.domibus.ext.services.DomibusConfigurationExtService;
import eu.domibus.plugin.fs.FSFilesManager;
import eu.domibus.plugin.fs.exception.FSSetUpException;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.apache.commons.vfs2.FileObject;
import org.apache.commons.vfs2.FileSystemException;
import org.apache.commons.vfs2.FileSystemManager;
import org.apache.commons.vfs2.VFS;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;

import static org.mockito.Mockito.*;

/**
 * @author FERNANDES Henrique, GONCALVES Bruno
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class FSPurgeFailedServiceTest {

    @InjectMocks
    private FSPurgeFailedService instance;

    @Mock
    private FSPluginProperties fsPluginProperties;

    @Mock
    private FSFilesManager fsFilesManager;

    @Mock
    private FSDomainService fsMultiTenancyService;

    @Mock
    private DomibusConfigurationExtService domibusConfigurationExtService;

    private FileObject rootDir;
    private FileObject failedFolder;
    private FileObject oldFile;
    private FileObject recentFile;

    @BeforeEach
    public void setUp() throws IOException {
        String location = "ram:///FSPurgeFailedServiceTest";

        FileSystemManager fsManager = VFS.getManager();
        rootDir = fsManager.resolveFile(location);
        rootDir.createFolder();

        failedFolder = rootDir.resolveFile(FSFilesManager.FAILED_FOLDER);
        failedFolder.createFolder();

        oldFile = failedFolder.resolveFile("old_3c5558e4-7b6d-11e7-bb31-be2e44b06b34@domibus.eu.xml");
        oldFile.createFile();
        // set modified time to 30s ago
        oldFile.getContent().setLastModifiedTime(System.currentTimeMillis() - 30000);

        recentFile = failedFolder.resolveFile("recent_3c5558e4-7b6d-11e7-bb31-be2e44b06b36@domibus.eu.xml");
        recentFile.createFile();
    }

    @AfterEach
    public void tearDown() throws FileSystemException {
        rootDir.close();
        failedFolder.close();
    }

    @Test
    public void testPurgeMessages() throws FileSystemException, FSSetUpException {
        final String domain = FSSendMessagesService.DEFAULT_DOMAIN;
        when(fsMultiTenancyService.getFSPluginDomain()).thenReturn(domain);
        when(fsFilesManager.setUpFileSystem(FSSendMessagesService.DEFAULT_DOMAIN)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.FAILED_FOLDER)).thenReturn(failedFolder);
        when(fsFilesManager.findAllDescendantFiles(failedFolder)).thenReturn(new FileObject[]{oldFile, recentFile});
        when(fsPluginProperties.getFailedPurgeExpired(FSSendMessagesService.DEFAULT_DOMAIN)).thenReturn(20);
        when(fsFilesManager.isFileOlderThan(recentFile, 20)).thenReturn(false);
        when(fsFilesManager.isFileOlderThan(oldFile, 20)).thenReturn(true);

        instance.purgeMessages(() -> false);

        InOrder inOrder = inOrder(fsFilesManager);
        inOrder.verify(fsFilesManager).deleteFile(oldFile);
    }

    @Test
    public void testPurgeMessages_Domain1_BadConfiguration() throws FileSystemException, FSSetUpException {

        when(fsMultiTenancyService.getFSPluginDomain()).thenReturn("DOMAIN1");

        when(fsFilesManager.setUpFileSystem("DOMAIN1")).thenThrow(new FSSetUpException("Test-forced exception"));

        instance.purgeMessages(() -> false);
        verify(fsFilesManager, atMost(0)).deleteFile(any());
    }

}
