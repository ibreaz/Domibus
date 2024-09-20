package eu.domibus.plugin.fs;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.plugin.fs.exception.FSPluginException;
import eu.domibus.plugin.fs.exception.FSSetUpException;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import mockit.*;
import mockit.integration.junit5.JMockitExtension;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.vfs2.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;

import javax.activation.DataHandler;
import java.io.IOException;

/**
 * @author FERNANDES Henrique, GONCALVES Bruno
 */
@ExtendWith(JMockitExtension.class)
public class FSFilesManagerTest {

    public static final String LOCATION = "ram:///FSFilesManagerTest";
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(FSFilesManagerTest.class);

    @Tested
    private FSFilesManager instance;

    @Injectable
    private FSPluginProperties fsPluginProperties;

    private FileObject rootDir;

    private FileObject contentFile;


    @Injectable
    private FileObject mockedRootDir;

    @Injectable
    protected FSFileNameHelper fsFileNameHelper;

    @BeforeEach
    public void setUp() throws IOException {
        FileSystemManager fsManager = VFS.getManager();
        rootDir = fsManager.resolveFile(LOCATION);
        rootDir.createFolder();
        contentFile = rootDir.resolveFile(FSFilesManager.OUTGOING_FOLDER).resolveFile("content.xml");
    }

    @AfterAll
    public static void tearDown() throws FileSystemException {
        FileSystemManager fsManager = VFS.getManager();
        FileObject root = fsManager.resolveFile(LOCATION);
        root.deleteAll();
        root.close();
    }

    // This test fails with a temporary filesystem
    @Test
    void testGetEnsureRootLocation_Auth() {
        String location = "ram:///FSFilesManagerTest";
        String domain = "domain";
        String user = "user";
        String password = "password";

        Assertions.assertThrows(FSSetUpException.class, () -> instance.getEnsureRootLocation(location, domain, user, password));
    }

    @Test
    void testGetEnsureRootLocation() throws Exception {
        String location = "ram:///FSFilesManagerTest";

        FileObject result = instance.getEnsureRootLocation(location);
        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.exists());
    }

    @Test
    void testGetEnsureChildFolder() throws Exception {
        String folderName = "samplefolder";

        FileObject result = instance.getEnsureChildFolder(rootDir, folderName);

        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.exists());
        Assertions.assertEquals(FileType.FOLDER, result.getType());
    }

    @Test
    void testGetEnsureChildFolder_FileSystemException() throws Exception {
        final String folderName = "samplefolder";

        new Expectations(instance) {{
            mockedRootDir.exists();
            result = true;

            mockedRootDir.resolveFile(folderName);
            result = new FileSystemException("some unexpected error");
        }};

        Assertions.assertThrows(FSSetUpException.class, () -> instance.getEnsureChildFolder(mockedRootDir, folderName));
    }

    @Test
    void testFindAllDescendantFiles() throws Exception {
        rootDir.resolveFile("file1").createFile();
        rootDir.resolveFile("file2").createFile();
        rootDir.resolveFile("file3").createFile();

        FileObject[] files = instance.findAllDescendantFiles(rootDir);

        Assertions.assertNotNull(files);
        for (FileObject file : files) {
            LOG.info("{}", file);
        }
        Assertions.assertEquals(3, files.length);
        Assertions.assertEquals("ram:///FSFilesManagerTest/file1", files[0].getName().getURI());
        Assertions.assertEquals("ram:///FSFilesManagerTest/file2", files[1].getName().getURI());
        Assertions.assertEquals("ram:///FSFilesManagerTest/file3", files[2].getName().getURI());
        rootDir.resolveFile("file1").delete();
        rootDir.resolveFile("file2").delete();
        rootDir.resolveFile("file3").delete();
    }

    @Test
    void testGetDataHandler() {
        DataHandler result = instance.getDataHandler(rootDir);

        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getDataSource());
    }

    @Test
    void testResolveSibling() throws Exception {
        FileObject result = instance.resolveSibling(rootDir, "siblingdir");

        Assertions.assertNotNull(result);
        Assertions.assertEquals("ram:///siblingdir", result.getName().getURI());
    }

    @Test
    void testRenameFile() throws Exception {

        rootDir.resolveFile("toberenamed").createFile();

        FileObject file = rootDir.resolveFile("toberenamed");

        long beforeMillis = System.currentTimeMillis();
        FileObject result = instance.renameFile(file, "renamed");
        long afterMillis = System.currentTimeMillis();

        Assertions.assertNotNull(result);
        Assertions.assertEquals("ram:///FSFilesManagerTest/renamed", result.getName().getURI());
        Assertions.assertTrue(result.exists());
        Assertions.assertTrue(result.getContent().getLastModifiedTime() >= beforeMillis);
        Assertions.assertTrue(result.getContent().getLastModifiedTime() <= afterMillis);

        result.delete();
    }

    // This test fails with a temporary filesystem
    @Test
    void testSetUpFileSystem_Domain() {
        new Expectations(instance) {{
            fsPluginProperties.getLocation("DOMAIN1");
            result = "ram:///FSFilesManagerTest/samplefolder";

            fsPluginProperties.getUser("DOMAIN1");
            result = "user";

            fsPluginProperties.getPassword("DOMAIN1");
            result = "secret";
        }};

        Assertions.assertThrows(FSSetUpException.class, () -> {
            try (FileObject file = instance.setUpFileSystem("DOMAIN1")) {
                LOG.trace("OK: [{}]", file);
            }
        });

    }

    @Test
    void testSetUpFileSystem_NoLocation() {
        new Expectations(instance) {{
            fsPluginProperties.getLocation("DOMAIN1");
            result = StringUtils.EMPTY;
        }};

        FSSetUpException domain1 = Assertions.assertThrows(FSSetUpException.class, () -> {
            try (FileObject file = instance.setUpFileSystem("DOMAIN1")) {
                LOG.trace("OK: [{}]", file);
            }
        });
        Assertions.assertTrue(domain1.getMessage().contains("Location folder is not set for domain"));

        new FullVerifications() {
        };
    }

    @Test
    void testSetUpFileSystem() throws Exception {
        new Expectations(instance) {{
            fsPluginProperties.getLocation(null);
            result = "ram:///FSFilesManagerTest";
        }};

        FileObject result = instance.setUpFileSystem(null);

        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.exists());
        Assertions.assertEquals("ram:///FSFilesManagerTest", result.getName().getURI());
    }

    @Test
    void testDeleteFile() throws Exception {
        FileObject file = rootDir.resolveFile("tobedeleted");
        file.createFile();

        boolean result = instance.deleteFile(file);

        Assertions.assertTrue(result);
        Assertions.assertFalse(file.exists());
    }

    @Test
    void testCloseAll(@Mocked final FileObject file1,
                             @Mocked final FileObject file2,
                             @Mocked final FileObject file3) throws FileSystemException {

        new Expectations(instance) {{
            file2.close();
            result = new FileSystemException("Test-forced exception");
        }};

        instance.closeAll(new FileObject[]{file1, file2, file3});

        new Verifications() {{
            file1.close();
            file2.close();
            file3.close();
        }};
    }

    @Test
    void testMoveFile() throws Exception {
        rootDir.resolveFile("targetfolder1/targetfolder2").createFolder();

        FileObject file = rootDir.resolveFile("tobemoved");
        file.createFile();

        FileObject targetFile = rootDir.resolveFile("targetfolder1/targetfolder2/moved");

        long beforeMillis = System.currentTimeMillis();
        instance.moveFile(file, targetFile);
        long afterMillis = System.currentTimeMillis();

        Assertions.assertTrue(targetFile.exists());
        Assertions.assertTrue(targetFile.getContent().getLastModifiedTime() >= beforeMillis);
        Assertions.assertTrue(targetFile.getContent().getLastModifiedTime() <= afterMillis);

        targetFile.delete();
        file.delete();
        rootDir.resolveFile("targetfolder1/targetfolder2").delete();
    }

    @Test
    void testCreateFile() throws Exception {
        try {
            instance.createFile(rootDir, "tobecreated", "withcontent");
        } catch (FileSystemException e) {
            if ("File closed.".equals(e.getMessage())) {
                LOG.trace("unit test workaround, file is being closed twice");
            } else {
                Assertions.fail();
            }
        }

        FileObject fileObject = rootDir.resolveFile("tobecreated");
        Assertions.assertTrue(fileObject.exists());
        fileObject.delete();
    }


    @Test
    void hasLockFile(@Injectable FileObject file,
                            @Injectable final FileObject lockFile) throws FileSystemException {
        new Expectations(instance) {{
            instance.resolveSibling(file, anyString);
            result = lockFile;

            lockFile.exists();
            result = true;
        }};

        final boolean hasLockFile = instance.hasLockFile(file);

        Assertions.assertTrue(hasLockFile);
    }

    @Test
    void createLockFile(@Injectable FileObject file,
                               @Injectable final FileObject lockFile) throws FileSystemException {
        new Expectations(instance) {{
            instance.resolveSibling(file, anyString);
            result = lockFile;
        }};

        instance.createLockFile(file);

        new Verifications() {{
            lockFile.createFile();
        }};
    }

    @Test
    void deleteLockFile(@Injectable FileObject file,
                               @Injectable final FileObject lockFile) throws FileSystemException {
        new Expectations(instance) {{
            instance.resolveSibling(file, anyString);
            result = lockFile;

            lockFile.exists();
            result = true;
        }};

        instance.deleteLockFile(file);

        new Verifications() {{
            lockFile.delete();
        }};
    }

    @Test
    void test_renameProcessedFile_Exception() throws FileSystemException {
        final String messageId = "3c5558e4-7b6d-11e7-bb31-be2e44b06b34@domibus.eu";
        final String newFileName = "content_" + messageId + ".xml";

        new Expectations(instance) {{
            fsFileNameHelper.deriveFileName("content.xml", messageId);
            result = newFileName;

            instance.renameFile(contentFile, newFileName);
            result = new FileSystemException("Unable to rename the file");
        }};

        Assertions.assertThrows(FSPluginException.class, () -> instance.renameProcessedFile(contentFile, messageId));
    }

    @Test
    void testHandleSendFailedMessage() throws FSSetUpException, IOException {
        final String domain = null; //root
        final String errorMessage = "mock error";
        final FileObject processableFile = contentFile;
        new Expectations(instance) {{
            instance.setUpFileSystem(domain);
            result = rootDir;

            instance.getEnsureChildFolder(rootDir, anyString);
            result = rootDir.resolveFile("testfolder");

            fsPluginProperties.isFailedActionDelete(domain);
            result = true;

            fsFileNameHelper.stripStatusSuffix(anyString);
            result = "test";
        }};

        instance.handleSendFailedMessage(processableFile, domain, errorMessage);

        new Verifications() {{
            instance.createFile((FileObject) any, anyString, anyString);
        }};
        rootDir.resolveFile("testfolder/test.error").delete();
    }

}
