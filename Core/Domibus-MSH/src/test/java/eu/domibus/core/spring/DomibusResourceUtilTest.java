package eu.domibus.core.spring;

import eu.domibus.configuration.spi.DomibusResource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * @author François Gautier
 * @since 6.0
 */
public class DomibusResourceUtilTest {

    private static final byte[] CONTENT = "key=value".getBytes(StandardCharsets.UTF_8);

    private final DomibusResourceUtil domibusResourceUtil = new DomibusResourceUtil();

    @Test
    public void getAsLines_iso88591() {
        List<String> lines = Arrays.asList("#domibus.userInput.whiteList=ß", "domibus.ui.title.name=Straße");
        byte[] content = String.join("\n", lines).getBytes(StandardCharsets.ISO_8859_1);

        Assertions.assertEquals(lines, domibusResourceUtil.getAsLines(domibusResource("domibus.properties", "domibus.properties", content)));
    }

    @Test
    public void getAsLines_utf8() {
        List<String> lines = Arrays.asList("#domibus.userInput.whiteList=ß", "subject=PL|ąćęłńóżź|ALPHA: α");
        byte[] content = String.join("\n", lines).getBytes(StandardCharsets.UTF_8);

        Assertions.assertEquals(lines, domibusResourceUtil.getAsLines(domibusResource("domibus.properties", "domibus.properties", content)));
    }

    @Test
    public void locationOf_fallsBackToTheName() {
        Assertions.assertEquals("/conf/domibus.properties", DomibusResourceUtil.locationOf(domibusResource("domibus.properties", "/conf/domibus.properties")));
        Assertions.assertEquals("domibus.properties", DomibusResourceUtil.locationOf(domibusResource("domibus.properties", " ")));
    }

    @Test
    public void domibusResourceToResource_describedByTheLocation() throws IOException {
        Resource resource = domibusResourceUtil.domibusResourceToResource(
                domibusResource("domibus.properties", "/opt/tomcat/conf/domibus/domibus.properties"));

        Assertions.assertEquals("/opt/tomcat/conf/domibus/domibus.properties", resource.getDescription());
        Assertions.assertArrayEquals(CONTENT, resource.getInputStream().readAllBytes());
    }

    @Test
    public void domibusResourceToResource_describedByTheNameWithoutLocation() {
        Resource resource = domibusResourceUtil.domibusResourceToResource(domibusResource("domibus.properties", null));

        Assertions.assertEquals("domibus.properties", resource.getDescription());
    }

    @Test
    public void domibusResourceToResource_defaultDescriptionWithoutLocationNorName() throws IOException {
        Resource resource = domibusResourceUtil.domibusResourceToResource(domibusResource(null, " "));

        Assertions.assertEquals("Byte array resource [resource loaded from byte array]", resource.getDescription());
        Assertions.assertArrayEquals(CONTENT, resource.getInputStream().readAllBytes());
    }

    @Test
    public void getAsLines_nextLineCharacterDoesNotSplitALine() {
        // 0x85 is NEXT LINE (U+0085) in ISO-8859-1, which java.util.Scanner#nextLine() would take as a line break.
        // With 0x81 (not defined in Windows-1252) the line stays read as ISO-8859-1, so it really contains U+0085.
        byte[] content = concat("domibus.security.key.private.password=pass".getBytes(StandardCharsets.US_ASCII),
                new byte[]{(byte) 0x85, (byte) 0x81}, "word\nother=value".getBytes(StandardCharsets.US_ASCII));

        List<String> lines = domibusResourceUtil.getAsLines(domibusResource("domibus.properties", "domibus.properties", content));

        Assertions.assertEquals(Arrays.asList("domibus.security.key.private.password=pass\u0085\u0081word", "other=value"), lines);
    }

    @Test
    public void getAsLines_windows1252Ellipsis() {
        // 0x85 alone is the ellipsis in Windows-1252, the "ANSI" encoding of Windows editors
        byte[] content = concat("domibus.ui.title.name=Domibus".getBytes(StandardCharsets.US_ASCII), new byte[]{(byte) 0x85});

        List<String> lines = domibusResourceUtil.getAsLines(domibusResource("domibus.properties", "domibus.properties", content));

        Assertions.assertEquals(List.of("domibus.ui.title.name=Domibus…"), lines);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            result.writeBytes(part);
        }
        return result.toByteArray();
    }

    @Test
    public void getAsLines_crOnlyLineEndings() {
        byte[] content = "a=Café\rb=2\r\nc=3".getBytes(StandardCharsets.UTF_8);

        List<String> lines = domibusResourceUtil.getAsLines(domibusResource("domibus.properties", null, content));

        Assertions.assertEquals(Arrays.asList("a=Café", "b=2", "c=3"), lines);
    }

    private static DomibusResource domibusResource(String name, String location) {
        return domibusResource(name, location, CONTENT);
    }

    private static DomibusResource domibusResource(String name, String location, byte[] content) {
        return new DomibusResource(name, null, location, null, new ByteArrayInputStream(content), null);
    }
}
