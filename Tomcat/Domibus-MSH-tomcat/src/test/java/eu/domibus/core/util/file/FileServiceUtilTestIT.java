package eu.domibus.core.util.file;

import eu.domibus.AbstractTomcatTestIT;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class FileServiceUtilTestIT extends AbstractTomcatTestIT {

    public static final String STRING = "Lorem ipsum dolor sit amet";

    @Autowired
    private FileTestService fileTestService;

    final File parentDir = new File("target/test");
    private File tmpFile;
    private File fileToCreate;

    @BeforeEach
    void setUp() throws IOException {
        tmpFile = File.createTempFile("test_", ".txt");
        Files.write(tmpFile.toPath(), STRING.getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() {
        FileUtils.deleteQuietly(tmpFile);
        FileUtils.deleteQuietly(fileToCreate);
    }

    @Test
    void deleteFileWithoutRollBack() {
        fileTestService.deleteFileSuccessfully(tmpFile);
        Assertions.assertFalse(tmpFile.exists(), "The file should have been deleted.");
    }

    @Test
    void deleteFileWithRollBack() {
        Assertions.assertThrows(DomibusFileException.class, () -> fileTestService.deleteFileRollBacked(tmpFile));
        Assertions.assertTrue(tmpFile.exists(), "The file should NOT have been deleted.");
    }

    @Test
    void createFileWithoutRollBack() throws IOException {
        fileToCreate = Path.of(tmpFile.getParentFile().getPath(), UUID.randomUUID().toString()).toFile();
        fileTestService.createFileSuccessfully(fileToCreate);
        Assertions.assertTrue(tmpFile.exists(), "The file should have created.");
    }

    @Test
    void createFileWithRollBack() {
        fileToCreate = Path.of(tmpFile.getParentFile().getPath(), UUID.randomUUID().toString()).toFile();
        Assertions.assertThrows(DomibusFileException.class, () -> fileTestService.createFileRollBacked(fileToCreate));
        Assertions.assertFalse(fileToCreate.exists(), "The file should NOT have been created.");
    }

    @Test
    void modifyFileWithoutRollBack() throws IOException {
        String contentModification = "Modification";
        fileTestService.modifyFileSuccessfully(tmpFile, contentModification);
        Assertions.assertEquals(contentModification, Files.readString(tmpFile.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void modifyFileWithRollBack() throws IOException {
        Assertions.assertThrows(DomibusFileException.class, () -> fileTestService.modifyFileRollBacked(tmpFile, "Modification"));
        Assertions.assertEquals(STRING, Files.readString(tmpFile.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void testCopyFile() throws IOException {
        final File file = copyContentToFile();
        FileUtils.delete(file);
    }

    private File copyContentToFile() throws IOException {
        String content = "hello";
        final File outputFile = new File(parentDir, "myfile" + System.nanoTime() + ".txt");

        final ByteArrayInputStream inputStream = new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
        new FileServiceUtilImpl().copyToFile(inputStream, outputFile);
        return outputFile;
    }

    @Disabled("Performance test")
    @Test
    void stressTestCopyFile() throws IOException, InterruptedException {
        Runnable copyToFileRunnable = () -> {
            try {
                copyContentToFile();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        List<Thread> threads = new ArrayList<>();
        final long start = System.currentTimeMillis();
        for (int i = 0; i < 500; i++) {
            final Thread thread = new Thread(copyToFileRunnable);
            threads.add(thread);
            thread.start();
        }
        for (int i = 0; i < 500; i++) {
            threads.get(i).join();
        }

        final long duration = System.currentTimeMillis() - start;
        System.out.println("-------------Duration in ms " + duration);

        FileUtils.deleteDirectory(parentDir);
    }
}
