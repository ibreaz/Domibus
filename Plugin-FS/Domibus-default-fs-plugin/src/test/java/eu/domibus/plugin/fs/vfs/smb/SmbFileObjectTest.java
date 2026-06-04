package eu.domibus.plugin.fs.vfs.smb;

import jcifs.smb.SmbFile;
import jcifs.smb.SmbFileInputStream;
import jcifs.smb.SmbFileOutputStream;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.vfs2.FileSystemException;
import org.apache.commons.vfs2.FileSystemOptions;
import org.apache.commons.vfs2.FileType;
import org.apache.commons.vfs2.auth.StaticUserAuthenticator;
import org.apache.commons.vfs2.impl.DefaultFileSystemConfigBuilder;
import org.apache.commons.vfs2.provider.AbstractFileName;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * @author FERNANDES Henrique, GONCALVES Bruno
 */
@SuppressWarnings("unused")
@ExtendWith(MockitoExtension.class)
public class SmbFileObjectTest {

    private SmbFileObject fileObject;

    private AbstractFileName name;

    private SmbFileSystem fileSystem;

    @Mock
    private SmbFile file;

    private FileSystemOptions defaultAuthOpts;

    private SmbFile tempSmbFile;

    private AbstractFileName tempName;

    @BeforeEach
    public void setUp() throws FileSystemException {
        defaultAuthOpts = new FileSystemOptions();
        StaticUserAuthenticator auth = new StaticUserAuthenticator("domain", "user", "password");
        DefaultFileSystemConfigBuilder.getInstance().setUserAuthenticator(defaultAuthOpts, auth);

        // smb://example.org/sharename/file1
        name = new SmbFileName("smb", "example.org", -1, null, null, null, "sharename", "/file1", FileType.FILE);
        fileSystem = new SmbFileSystem(name, defaultAuthOpts);
        fileObject = new SmbFileObject(name, fileSystem);

        final String tempPath = "/tmp_smb_file_object_test_" + System.nanoTime();
        tempName = new SmbFileName("smb", "example.org", -1, null, null, null, "sharename", tempPath, FileType.FILE);
        tempSmbFile = createSmbFile(fileObject, tempName);
        if (tempSmbFile != null) {
            try {
            if (!tempSmbFile.exists()) {
                tempSmbFile.createNewFile();
            }
                ReflectionTestUtils.setField(fileObject, "file", tempSmbFile);
            } catch (Exception ignored) {
                // Some test environments do not expose an SMB endpoint; tests that need mocks can still override the file field.
            }
        }
    }

    @AfterEach
    public void tearDown() {
        try {
            if (tempSmbFile != null && tempSmbFile.exists()) {
                tempSmbFile.delete();
            }
        } catch (Exception ignored) {
            // Best-effort cleanup for remote SMB test file.
        }
        fileSystem.close();
    }

    private SmbFile createSmbFile(final SmbFileObject smbFileObject, final AbstractFileName fileName) {
        try {
            Method createSmbFileMethod = SmbFileObject.class.getDeclaredMethod("createSmbFile", org.apache.commons.vfs2.FileName.class);
            createSmbFileMethod.setAccessible(true);
            return (SmbFile) createSmbFileMethod.invoke(smbFileObject, fileName);
        } catch (Exception e) {
            return null;
        }
    }

    @Test
    public void testDoAttach() throws Exception {
        Assumptions.assumeTrue(tempSmbFile != null, "SMB host is not reachable in this environment");

        fileObject.doAttach();

        SmbFile result = (SmbFile) getPrivateField(fileObject, "file");

        Assertions.assertNotNull(result);
    }

    @Test
    public void testDoDetach() throws Exception {
        fileObject.doDetach();
        SmbFile result = (SmbFile) getPrivateField(fileObject, "file");
        Assertions.assertNull(result);
    }

@Test
    public void testDoGetType_File() throws Exception {
        Mockito.when(file.exists()).thenReturn(true);
        Mockito.when(file.isDirectory()).thenReturn(false);
        Mockito.when(file.isFile()).thenReturn(true);
        ReflectionTestUtils.setField(fileObject, "file", file);
        FileType result = fileObject.doGetType();
        Assertions.assertEquals(FileType.FILE, result);
    }

@Test
    public void testDoGetType_Folder() throws Exception {
        Mockito.when(file.exists()).thenReturn(true);
        Mockito.when(file.isDirectory()).thenReturn(true);
        ReflectionTestUtils.setField(fileObject, "file", file);
        FileType result = fileObject.doGetType();
        Assertions.assertEquals(FileType.FOLDER, result);
    }

@Test
    public void testDoGetType_Imaginary() throws Exception {
        Mockito.when(file.exists()).thenReturn(false);
        ReflectionTestUtils.setField(fileObject, "file", file);
        FileType result = fileObject.doGetType();
        Assertions.assertEquals(FileType.IMAGINARY, result);
    }

@Test
    void testDoGetType_None() throws Exception {
        Mockito.when(file.exists()).thenReturn(true);
        Mockito.when(file.isDirectory()).thenReturn(false);
        Mockito.when(file.isFile()).thenReturn(false);
        ReflectionTestUtils.setField(fileObject, "file", file);
        Assertions.assertThrows(FileSystemException.class, () -> fileObject.doGetType());
    }

@Test
    public void testDoListChildren() throws Exception {
        final String[] childList = new String[]{
                "smb://example.org/sharename/file1/child1",
                "smb://example.org/sharename/file1/child2"
        };
        Mockito.when(file.isDirectory()).thenReturn(true);
        Mockito.when(file.list()).thenReturn(childList);
        ReflectionTestUtils.setField(fileObject, "file", file);
        String[] result = fileObject.doListChildren();
        Assertions.assertArrayEquals(childList, result);
    }

@Test
    public void testDoListChildren_NotDirectory() throws Exception {
        Mockito.when(file.isDirectory()).thenReturn(false);
        ReflectionTestUtils.setField(fileObject, "file", file);
        String[] result = fileObject.doListChildren();
        Assertions.assertArrayEquals(ArrayUtils.EMPTY_STRING_ARRAY, result);
    }

@Test
    public void testDoIsHidden() throws Exception {
        Mockito.when(file.isHidden()).thenReturn(true);
        ReflectionTestUtils.setField(fileObject, "file", file);
        boolean result = fileObject.doIsHidden();
        Assertions.assertTrue(result);
    }

@Test
    public void testDoDelete() throws Exception {
        ReflectionTestUtils.setField(fileObject, "file", file);
        fileObject.doDelete();
        Mockito.verify(file).delete();
    }

    @Test
    @Disabled("EDELIVERY-6896")
    public void testDoRename( final SmbFile mockFile) throws Exception {
        AbstractFileName name2 = new SmbFileName("smb", "example.org", -1, null, null, null, "sharename", "/file2", FileType.FILE);
        SmbFileSystem fileSystem2 = new SmbFileSystem(name, defaultAuthOpts);

//        new Expectations() {{
//            mockFile.isDirectory();
//            result = false;
//        }};

        fileObject.doRename(new SmbFileObject(name2, fileSystem2));

//        new VerificationsInOrder() {{
////            file.renameTo(mockFile);
//        }};

        SmbFile result = (SmbFile) getPrivateField(fileObject, "file");

        Assertions.assertNotNull(result);
    }

    @Test
    @Disabled("EDELIVERY-6896")
    public void testDoCreateFolder( final SmbFile file) throws Exception {
        ReflectionTestUtils.setField(fileObject, "file", file);
//        new Expectations() {{
//            SmbFile mockFile1 = new SmbFile("smb://example.org/sharename/file1", (NtlmPasswordAuthentication) any);
//            mockFile1.isDirectory();
//            result = true;
//
//            mockFile1.toString();
//            result = "smb://example.org/sharename/file1";
//
//            SmbFile mockFile2 = new SmbFile("smb://example.org/sharename/file1/", (NtlmPasswordAuthentication) any);
//        }};

        fileObject.doCreateFolder();

        SmbFile result = (SmbFile) getPrivateField(fileObject, "file");

        Assertions.assertNotNull(result);
    }

@Test
    public void testDoGetContentSize() throws Exception {
        Mockito.when(file.length()).thenReturn(12345L);
        ReflectionTestUtils.setField(fileObject, "file", file);
        long result = fileObject.doGetContentSize();
        Assertions.assertEquals(12345, result);
    }

@Test
    public void testDoGetLastModifiedTime() throws Exception {
        Mockito.when(file.getLastModified()).thenReturn(1503495641984L);
        ReflectionTestUtils.setField(fileObject, "file", file);
        long result = fileObject.doGetLastModifiedTime();
        Assertions.assertEquals(1503495641984L, result);
    }

    @Test
    public void testDoGetInputStream() throws Exception {
        Assumptions.assumeTrue(tempSmbFile != null, "SMB host is not reachable in this environment");

//        new Expectations() {{
//        }};
        SmbFileInputStream result = (SmbFileInputStream) fileObject.doGetInputStream();

        Assertions.assertNotNull(result);
    }

    @Test
    public void testDoGetOutputStream() throws Exception {
        Assumptions.assumeTrue(tempSmbFile != null, "SMB host is not reachable in this environment");

        SmbFileOutputStream result = (SmbFileOutputStream) fileObject.doGetOutputStream(true);

        Assertions.assertNotNull(result);
    }

@Test
    public void testDoSetLastModifiedTime() throws Exception {
        ReflectionTestUtils.setField(fileObject, "file", file);
        boolean result = fileObject.doSetLastModifiedTime(1503495641984L);
        Mockito.verify(file).setLastModified(1503495641984L);
        Assertions.assertTrue(result);
    }

    private Object getPrivateField(final Object object, final String field) throws IllegalArgumentException, NoSuchFieldException, IllegalAccessException, SecurityException {
        Field privateStringField = SmbFileObject.class.getDeclaredField(field);
        privateStringField.setAccessible(true);
        return privateStringField.get(object);
    }

}
