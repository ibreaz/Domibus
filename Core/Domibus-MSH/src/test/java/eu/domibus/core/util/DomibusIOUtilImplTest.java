package eu.domibus.core.util;

import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.spring.DomibusResourceUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * @since 5.2.2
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
    public void linesToInputStream_writesUtf8() throws IOException {
        byte[] written = domibusIOUtil.linesToInputStream(LINES).readAllBytes();
        Assertions.assertEquals(LINES, new String(written, StandardCharsets.UTF_8).lines().toList());
        Assertions.assertEquals(LINES, domibusIOUtil.readLines(new ByteArrayInputStream(written)));
    }

    @Test
    public void domibusResourceGetAsLines_iso88591() {
        DomibusResource resource = new DomibusResource("domibus.properties", "domibus.properties", "domibus.properties", null,
                new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.ISO_8859_1)), null);
        Assertions.assertEquals(LINES, new DomibusResourceUtil().getAsLines(resource));
    }

    @Test
    public void domibusResourceGetAsLines_utf8() {
        DomibusResource resource = new DomibusResource("domibus.properties", "domibus.properties", "domibus.properties", null,
                new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.UTF_8)), null);
        Assertions.assertEquals(LINES, new DomibusResourceUtil().getAsLines(resource));
    }
}
