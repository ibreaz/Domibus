package eu.domibus.core.util;

import eu.domibus.api.exceptions.DomibusCoreException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * @author François Gautier
 * @since 6.0
 */
public class DomibusIOUtilImplTest {

    private static final List<String> LINES = Arrays.asList("#domibus.userInput.whiteList=ß", "domibus.ui.title.name=Straße");
    private static final String CONTENT = String.join("\n", LINES);

    private final DomibusIOUtilImpl domibusIOUtil = new DomibusIOUtilImpl();

    @Test
    public void readLines_utf8() {
        Assertions.assertEquals(LINES, domibusIOUtil.readLines(new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    public void readLines_iso88591() {
        Assertions.assertEquals(LINES, domibusIOUtil.readLines(new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.ISO_8859_1))));
    }

    @Test
    public void readLines_readErrorIsNotHiddenByACloseError() {
        InputStream failingStream = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("read error");
            }

            @Override
            public void close() throws IOException {
                throw new IOException("close error");
            }
        };

        DomibusCoreException exception = Assertions.assertThrows(DomibusCoreException.class, () -> domibusIOUtil.readLines(failingStream));

        Assertions.assertTrue(exception.getMessage().contains("Could not read the lines of [unknown]"), exception.getMessage());
        Assertions.assertEquals("read error", exception.getCause().getMessage());
        Assertions.assertEquals("close error", exception.getCause().getSuppressed()[0].getMessage());
    }

    @Test
    public void readSaveRead_keepsTheCharactersOfAWindows1252File() throws IOException {
        // what PropertyChangeManager does when a property is changed from the admin console
        List<String> lines = Arrays.asList("#domibus.userInput.whiteList=ß", "domibus.security.key.private.password=12€", "domibus.ui.title.name=Domibus’ Straße");
        byte[] windows1252File = String.join("\r\n", lines).getBytes(Charset.forName("windows-1252"));

        List<String> read = domibusIOUtil.readLines(new ByteArrayInputStream(windows1252File), "domibus.properties");
        byte[] saved = domibusIOUtil.linesToInputStream(read).readAllBytes();

        Assertions.assertEquals(lines, read);
        Assertions.assertEquals(lines, new String(saved, StandardCharsets.UTF_8).lines().toList(), "the saved file is UTF-8");
        Assertions.assertEquals(lines, domibusIOUtil.readLines(new ByteArrayInputStream(saved), "domibus.properties"));
    }

    @Test
    public void linesToInputStream_writesUtf8() throws IOException {
        byte[] written = domibusIOUtil.linesToInputStream(LINES).readAllBytes();
        Assertions.assertEquals(LINES, new String(written, StandardCharsets.UTF_8).lines().toList());
        Assertions.assertEquals(LINES, domibusIOUtil.readLines(new ByteArrayInputStream(written)));
    }
}
