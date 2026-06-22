package eu.domibus.core.util;

import eu.domibus.api.payload.DomibusPayloadException;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@ExtendWith(MockitoExtension.class)
class FileSystemFileManagerSpiPathTraversalTest {

    private FileSystemFileManagerSpi fileSystemFileManagerSpi;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    private Path tempDir;

    @BeforeEach
    void setUp() throws IOException {
        tempDir = Files.createTempDirectory(Paths.get("target"), "traversal-test");
        fileSystemFileManagerSpi = new FileSystemFileManagerSpi(domibusPropertyProvider) {
            @Override
            public File getStorageDirectory(String domain) {
                return null;
            }

            @Override
            public String getAbsoluteLocation(String currentDomain, String absoluteFolderLocation) {
                return null;
            }
        };
    }

    @AfterEach
    void tearDown() throws IOException {
        FileUtils.deleteDirectory(tempDir.toFile());
    }

    @Test
    void testGetStreamForStoringFromBase_PathTraversal() throws IOException {
        String baseLocation = tempDir.resolve("base").toAbsolutePath().toString();
        Files.createDirectories(Paths.get(baseLocation));

        String relativePathOutside = "../outside.txt";

        // This should now fail with DomibusPayloadException
        Assertions.assertThrows(DomibusPayloadException.class, () -> {
            fileSystemFileManagerSpi.getStreamForStoringFromBase(baseLocation, relativePathOutside);
        });

        File outsideFile = tempDir.resolve("outside.txt").toFile();
        Assertions.assertFalse(outsideFile.exists(), "File should NOT have been created outside base directory");
    }

    @Test
    void testGetStreamForStoringFromBase_ValidPath() throws IOException {
        String baseLocation = tempDir.resolve("base").toAbsolutePath().toString();
        Files.createDirectories(Paths.get(baseLocation));

        String relativePathInside = "inside/test.txt";

        OutputStream os = fileSystemFileManagerSpi.getStreamForStoringFromBase(baseLocation, relativePathInside);
        os.close();

        File insideFile = new File(baseLocation, relativePathInside);
        Assertions.assertTrue(insideFile.exists(), "File should have been created inside base directory");
    }
    
    @Test
    void testValidateFileWithinBase_Valid() throws IOException {
        File base = tempDir.resolve("base").toFile();
        Files.createDirectories(base.toPath());
        File file = new File(base, "valid.txt");

        Assertions.assertDoesNotThrow(() -> {
            fileSystemFileManagerSpi.validateFileWithinBase(base, file);
        });
    }

    @Test
    void testValidateFileWithinBase_Traversal() throws IOException {
        File base = tempDir.resolve("base").toFile();
        Files.createDirectories(base.toPath());
        File file = new File(base, "../traversal.txt");

        Assertions.assertThrows(DomibusPayloadException.class, () -> {
            fileSystemFileManagerSpi.validateFileWithinBase(base, file);
        });
    }
}
