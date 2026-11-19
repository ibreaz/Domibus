package eu.domibus.core.property;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.PropertiesFactoryBean;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * @since 6.0
 */
public class PropertiesFileDecoderTest {

    private static final String SOURCE = "domibus.properties";
    private static final String WHITE_LIST_LINE = "#domibus.userInput.whiteList=ß";
    private static final String CONTENT = WHITE_LIST_LINE + "\n" + "domibus.ui.title.name=Straße\n";
    private static final String NON_LATIN_1_VALUE = "PL|ąćęłńóżź|ALPHA: α";
    private static final byte[] UTF_8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    @Test
    public void decode_utf8() {
        Assertions.assertEquals(CONTENT, PropertiesFileDecoder.decode(CONTENT.getBytes(StandardCharsets.UTF_8), SOURCE));
    }

    @Test
    public void decode_iso88591FallsBack() {
        Assertions.assertEquals(CONTENT, PropertiesFileDecoder.decode(CONTENT.getBytes(StandardCharsets.ISO_8859_1), SOURCE));
    }

    @Test
    public void decode_utf8NonLatin1Characters() {
        String content = "subject=" + NON_LATIN_1_VALUE;
        Assertions.assertEquals(content, PropertiesFileDecoder.decode(content.getBytes(StandardCharsets.UTF_8), SOURCE));
    }

    @Test
    public void decode_emptyAndNull() {
        Assertions.assertEquals("", PropertiesFileDecoder.decode(new byte[0], SOURCE));
        Assertions.assertEquals("", PropertiesFileDecoder.decode((byte[]) null, null));
    }

    @Test
    public void decode_removesUtf8Bom() {
        Assertions.assertEquals(CONTENT, PropertiesFileDecoder.decode(withBom(CONTENT.getBytes(StandardCharsets.UTF_8)), SOURCE));
    }

    @Test
    public void decode_removesUtf8BomOfAFileFallingBackToIso88591() {
        Assertions.assertEquals(CONTENT, PropertiesFileDecoder.decode(withBom(CONTENT.getBytes(StandardCharsets.ISO_8859_1)), SOURCE));
    }

    @Test
    public void invalidUtf8Offset_pointsToTheFirstInvalidByte() {
        Assertions.assertEquals(-1, PropertiesFileDecoder.invalidUtf8Offset(CONTENT.getBytes(StandardCharsets.UTF_8)));
        Assertions.assertEquals(WHITE_LIST_LINE.indexOf('ß'), PropertiesFileDecoder.invalidUtf8Offset(CONTENT.getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    public void lineNumber() {
        byte[] content = "a=1\nb=2\n#c=ß".getBytes(StandardCharsets.ISO_8859_1);
        Assertions.assertEquals(1, PropertiesFileDecoder.lineNumber(content, 0));
        Assertions.assertEquals(2, PropertiesFileDecoder.lineNumber(content, 4));
        Assertions.assertEquals(3, PropertiesFileDecoder.lineNumber(content, PropertiesFileDecoder.invalidUtf8Offset(content)));
    }

    @Test
    public void load_utf8File() throws IOException {
        Properties properties = PropertiesFileDecoder.load(new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.UTF_8)), SOURCE);
        Assertions.assertEquals("Straße", properties.getProperty("domibus.ui.title.name"));
    }

    @Test
    public void load_iso88591File() throws IOException {
        Properties properties = PropertiesFileDecoder.load(new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.ISO_8859_1)), SOURCE);
        Assertions.assertEquals("Straße", properties.getProperty("domibus.ui.title.name"));
    }

    @Test
    public void load_iso88591CharacterOnlyInCommentDoesNotBreakAsciiValues() throws IOException {
        byte[] content = (WHITE_LIST_LINE + "\n" + "domibus.ui.title.name=Domibus\n").getBytes(StandardCharsets.ISO_8859_1);
        Properties properties = PropertiesFileDecoder.load(new ByteArrayInputStream(content), SOURCE);
        Assertions.assertEquals("Domibus", properties.getProperty("domibus.ui.title.name"));
        Assertions.assertEquals(1, properties.size());
    }

    @Test
    public void load_mixedEncodingsFileIsReadAsIso88591() throws IOException {
        byte[] isoComment = (WHITE_LIST_LINE + "\n").getBytes(StandardCharsets.ISO_8859_1);
        byte[] utf8Value = ("subject=" + NON_LATIN_1_VALUE).getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[isoComment.length + utf8Value.length];
        System.arraycopy(isoComment, 0, content, 0, isoComment.length);
        System.arraycopy(utf8Value, 0, content, isoComment.length, utf8Value.length);

        Properties properties = PropertiesFileDecoder.load(new ByteArrayInputStream(content), SOURCE);

        Assertions.assertEquals(new String(utf8Value, StandardCharsets.ISO_8859_1).substring("subject=".length()), properties.getProperty("subject"));
    }

    @Test
    public void load_unicodeEscapesStillWork() throws IOException {
        byte[] content = "key=Stra\\u00dfe".getBytes(StandardCharsets.US_ASCII);
        Assertions.assertEquals("Straße", PropertiesFileDecoder.load(new ByteArrayInputStream(content), SOURCE).getProperty("key"));
    }

    @Test
    public void propertiesFactoryBean_readsBothEncodings() throws IOException {
        PropertiesFactoryBean factoryBean = PropertiesFileDecoder.newPropertiesFactoryBean();
        factoryBean.setSingleton(false);
        factoryBean.setLocations(
                new ByteArrayResource(("a=" + NON_LATIN_1_VALUE).getBytes(StandardCharsets.UTF_8)),
                new ByteArrayResource(CONTENT.getBytes(StandardCharsets.ISO_8859_1)));

        Properties properties = factoryBean.getObject();

        Assertions.assertEquals(NON_LATIN_1_VALUE, properties.getProperty("a"));
        Assertions.assertEquals("Straße", properties.getProperty("domibus.ui.title.name"));
    }

    @Test
    public void propertiesFactoryBean_singleLocation() throws IOException {
        PropertiesFactoryBean factoryBean = PropertiesFileDecoder.newPropertiesFactoryBean();
        factoryBean.setSingleton(false);
        factoryBean.setLocation(new ByteArrayResource(CONTENT.getBytes(StandardCharsets.ISO_8859_1)));

        Assertions.assertEquals("Straße", factoryBean.getObject().getProperty("domibus.ui.title.name"));
    }

    @Test
    public void propertiesFactoryBean_laterLocationsOverrideEarlierOnes() throws IOException {
        PropertiesFactoryBean factoryBean = PropertiesFileDecoder.newPropertiesFactoryBean();
        factoryBean.setSingleton(false);
        factoryBean.setLocations(
                new ByteArrayResource("key=default".getBytes(StandardCharsets.UTF_8)),
                new ByteArrayResource("key=Straße".getBytes(StandardCharsets.UTF_8)));

        Assertions.assertEquals("Straße", factoryBean.getObject().getProperty("key"));
    }

    @Test
    public void propertiesFactoryBean_missingLocationIgnoredOnlyWhenAsked() throws IOException {
        ClassPathResource missing = new ClassPathResource("config/does-not-exist.properties");
        ByteArrayResource existing = new ByteArrayResource("key=value".getBytes(StandardCharsets.UTF_8));

        PropertiesFactoryBean ignoring = PropertiesFileDecoder.newPropertiesFactoryBean();
        ignoring.setSingleton(false);
        ignoring.setIgnoreResourceNotFound(true);
        ignoring.setLocations(missing, existing);
        Assertions.assertEquals("value", ignoring.getObject().getProperty("key"));

        PropertiesFactoryBean failing = PropertiesFileDecoder.newPropertiesFactoryBean();
        failing.setSingleton(false);
        failing.setLocations(missing, existing);
        Assertions.assertThrows(FileNotFoundException.class, failing::getObject);
    }

    private static byte[] withBom(byte[] content) {
        byte[] result = new byte[UTF_8_BOM.length + content.length];
        System.arraycopy(UTF_8_BOM, 0, result, 0, UTF_8_BOM.length);
        System.arraycopy(content, 0, result, UTF_8_BOM.length, content.length);
        return result;
    }
}
