package eu.domibus.core.property;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * @author François Gautier
 * @since 6.0
 */
public class PropertyUtilsFileEncodingTest {

    private static final String PROPERTY_NAME = "domibus.test.propertyUtils.fileEncoding";

    private static final String CONTENT = "#domibus.userInput.whiteList=ß\n" + PROPERTY_NAME + "=Straße\n";

    @TempDir
    Path tempDir;

    @Test
    public void getPropertyValue_iso88591File() throws IOException {
        Path file = Files.write(tempDir.resolve("domibus.properties"), CONTENT.getBytes(StandardCharsets.ISO_8859_1));

        Assertions.assertEquals("Straße", PropertyUtils.getPropertyValue(PROPERTY_NAME, Optional.of(file)));
    }

    @Test
    public void getPropertyValue_utf8File() throws IOException {
        Path file = Files.write(tempDir.resolve("domibus.properties"), CONTENT.getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals("Straße", PropertyUtils.getPropertyValue(PROPERTY_NAME, Optional.of(file)));
    }

    @Test
    public void getPropertyValue_iso88591CommentAndMissingProperty() throws IOException {
        Path file = Files.write(tempDir.resolve("domibus.properties"), "#domibus.userInput.whiteList=ß\n".getBytes(StandardCharsets.ISO_8859_1));

        Assertions.assertEquals("", PropertyUtils.getPropertyValue(PROPERTY_NAME, Optional.of(file)));
    }
}
