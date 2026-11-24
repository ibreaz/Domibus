package eu.domibus.core.property;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.PropertiesFactoryBean;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * @since 6.0
 */
public class PropertiesFileDecoderTest {

    private static final String SOURCE = "domibus.properties";
    private static final String WHITE_LIST_LINE = "#domibus.userInput.whiteList=ß";
    private static final List<String> LINES = Arrays.asList(WHITE_LIST_LINE, "domibus.ui.title.name=Straße");
    private static final String CONTENT = String.join("\n", LINES) + "\n";
    private static final String NON_LATIN_1_VALUE = "PL|ąćęłńóżź|ALPHA: α";
    private static final byte[] UTF_8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    @Test
    public void decodeLines_utf8() throws IOException {
        Assertions.assertEquals(LINES, decodeLines(CONTENT.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void decodeLines_iso88591FallsBack() throws IOException {
        Assertions.assertEquals(LINES, decodeLines(CONTENT.getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    public void decodeLines_utf8NonLatin1Characters() throws IOException {
        String line = "subject=" + NON_LATIN_1_VALUE;
        Assertions.assertEquals(Collections.singletonList(line), decodeLines(line.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void decodeLines_empty() throws IOException {
        Assertions.assertEquals(Collections.emptyList(), decodeLines(new byte[0]));
    }

    @Test
    public void decodeLines_removesUtf8Bom() throws IOException {
        List<ILoggingEvent> events = eventsOf(() -> Assertions.assertEquals(LINES, decodeLines(withBom(CONTENT.getBytes(StandardCharsets.UTF_8)))));

        Assertions.assertTrue(events.stream().anyMatch(event -> event.getFormattedMessage().equals(
                "Removed the UTF-8 byte order mark at the start of the properties file [" + SOURCE + "]")), events::toString);
    }

    @Test
    public void decodeLines_removesUtf8BomOfAFileFallingBackToIso88591() throws IOException {
        Assertions.assertEquals(LINES, decodeLines(withBom(CONTENT.getBytes(StandardCharsets.ISO_8859_1))));
    }

    @Test
    public void decodeLines_bomOnlyFileHasNoLine() throws IOException {
        Assertions.assertEquals(Collections.emptyList(), decodeLines(UTF_8_BOM));
    }

    @Test
    public void describeLine() {
        Assertions.assertEquals("property [a.b]", PropertiesFileDecoder.describeLine(List.of("a.b=ß"), 0));
        Assertions.assertEquals("property [a.b]", PropertiesFileDecoder.describeLine(List.of("a.b ß"), 0));
        Assertions.assertEquals("property [a:b]", PropertiesFileDecoder.describeLine(List.of("a\\:b:ß"), 0));
        Assertions.assertEquals("property [list]", PropertiesFileDecoder.describeLine(List.of("x=1", "list=a,\\", "  ß"), 2));
        Assertions.assertEquals("property [y]", PropertiesFileDecoder.describeLine(List.of("x=C:\\\\dir\\\\", "y=ß"), 1));
        Assertions.assertEquals("comment", PropertiesFileDecoder.describeLine(List.of("  # Straße"), 0));
        Assertions.assertEquals("comment", PropertiesFileDecoder.describeLine(List.of("! Straße"), 0));
    }

    @Test
    public void describeLine_unknownWhenTheLineIsNotAPropertyWithAValue() {
        // a part of a password on its own line: Properties.load would see a key without value, which must not be logged
        Assertions.assertEquals("unknown", PropertiesFileDecoder.describeLine(List.of("password=first", "paßwortSecondHalf"), 1));
        Assertions.assertEquals("unknown", PropertiesFileDecoder.describeLine(List.of("emptyß="), 0));
        // a Windows path is a malformed unicode escape for Properties.load: still a property line, not a comment
        Assertions.assertEquals("unknown", PropertiesFileDecoder.describeLine(List.of("some.dir=C:\\users\\Straße"), 0));
    }

    @Test
    public void decodeLines_logsTheDecodingErrorWithItsStackTrace() throws IOException {
        List<ILoggingEvent> events = eventsOf(() -> decodeLines(CONTENT.getBytes(StandardCharsets.ISO_8859_1)));

        ILoggingEvent lineEvent = events.stream()
                .filter(event -> event.getLevel() == Level.DEBUG && event.getFormattedMessage().startsWith("Line [1] of the properties file [" + SOURCE + "]"))
                .findFirst().orElseThrow(() -> new AssertionError(events.toString()));
        Assertions.assertNotNull(lineEvent.getThrowableProxy(), "the decoding exception must be logged");
        Assertions.assertFalse(lineEvent.getFormattedMessage().contains("ß"), "the line content must not be logged");
    }

    @Test
    public void decodeLines_crOnlyLineEndingsLineByLine() throws IOException {
        byte[] content = concat(
                "domibus.ui.title.name=Café\r".getBytes(StandardCharsets.UTF_8),
                "domibus.ui.title.other=Domibus\r".getBytes(StandardCharsets.UTF_8),
                "#domibus.userInput.whiteList=ß\r".getBytes(StandardCharsets.ISO_8859_1),
                ("subject=" + NON_LATIN_1_VALUE).getBytes(StandardCharsets.UTF_8));

        List<String> warnings = warningsOf(() -> Assertions.assertEquals(
                Arrays.asList("domibus.ui.title.name=Café", "domibus.ui.title.other=Domibus", "#domibus.userInput.whiteList=ß", "subject=" + NON_LATIN_1_VALUE),
                decodeLines(content)));

        Assertions.assertEquals(1, warnings.size(), warnings::toString);
        Assertions.assertTrue(warnings.get(0).startsWith("The properties file [" + SOURCE + "] is not valid UTF-8 on the lines [3 (comment)]"), warnings.get(0));
    }

    @Test
    public void decodeLines_mixedLineEndingsAreCountedLikePropertiesLoad() throws IOException {
        byte[] content = concat(
                "a=1\r\n".getBytes(StandardCharsets.UTF_8),
                "b=ß\n".getBytes(StandardCharsets.ISO_8859_1),
                "\r\n".getBytes(StandardCharsets.UTF_8),
                "c=Café\r".getBytes(StandardCharsets.UTF_8),
                "d=ß".getBytes(StandardCharsets.ISO_8859_1));

        List<String> warnings = warningsOf(() -> Assertions.assertEquals(Arrays.asList("a=1", "b=ß", "", "c=Café", "d=ß"), decodeLines(content)));

        Assertions.assertEquals(1, warnings.size(), warnings::toString);
        Assertions.assertTrue(warnings.get(0).contains("on the lines [2 (property [b]), 5 (property [d])]"), warnings.get(0));
    }

    @Test
    public void decodeLines_warningNamesThePropertiesButNotTheirValues() throws IOException {
        byte[] content = concat(
                "domibus.ui.title.name=Café\n".getBytes(StandardCharsets.UTF_8),
                "  # Straße\n".getBytes(StandardCharsets.ISO_8859_1),
                "domibus.security.key.private.password=paßwort\n".getBytes(StandardCharsets.ISO_8859_1),
                "domibus.userInput.whiteList = a,\\\n".getBytes(StandardCharsets.UTF_8),
                "    ß\n".getBytes(StandardCharsets.ISO_8859_1),
                "domibus.config.location=C:\\\\domibus\\\\\n".getBytes(StandardCharsets.UTF_8),
                "other\\:key:Straße".getBytes(StandardCharsets.ISO_8859_1));

        List<String> warnings = warningsOf(() -> decodeLines(content));

        Assertions.assertEquals(1, warnings.size(), warnings::toString);
        Assertions.assertEquals("The properties file [" + SOURCE + "] is not valid UTF-8 on the lines " +
                        "[2 (comment), 3 (property [domibus.security.key.private.password]), 5 (property [domibus.userInput.whiteList]), 7 (property [other:key])]: " +
                        "these lines are read as ISO-8859-1. Save the file as UTF-8 to make sure all the special characters are read correctly.",
                warnings.get(0));
        Assertions.assertFalse(warnings.get(0).contains("paßwort"), "the values must not be logged");
    }

    @Test
    public void load_utf8File() throws IOException {
        Properties properties = load(CONTENT.getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals("Straße", properties.getProperty("domibus.ui.title.name"));
    }

    @Test
    public void load_iso88591File() throws IOException {
        Properties properties = load(CONTENT.getBytes(StandardCharsets.ISO_8859_1));
        Assertions.assertEquals("Straße", properties.getProperty("domibus.ui.title.name"));
    }

    @Test
    public void load_iso88591CharacterOnlyInCommentDoesNotBreakAsciiValues() throws IOException {
        Properties properties = load((WHITE_LIST_LINE + "\n" + "domibus.ui.title.name=Domibus\n").getBytes(StandardCharsets.ISO_8859_1));
        Assertions.assertEquals("Domibus", properties.getProperty("domibus.ui.title.name"));
        Assertions.assertEquals(1, properties.size());
    }

    @Test
    public void load_iso88591CommentDoesNotChangeUtf8Values() throws IOException {
        Properties properties = load(concat(
                (WHITE_LIST_LINE + "\n").getBytes(StandardCharsets.ISO_8859_1),
                ("domibus.ui.title.name=Café\nsubject=" + NON_LATIN_1_VALUE).getBytes(StandardCharsets.UTF_8)));

        Assertions.assertEquals("Café", properties.getProperty("domibus.ui.title.name"));
        Assertions.assertEquals(NON_LATIN_1_VALUE, properties.getProperty("subject"));
    }

    @Test
    public void load_continuationLines() throws IOException {
        Properties properties = load(concat(
                "list=a,\\\n".getBytes(StandardCharsets.UTF_8),
                "  ß,\\\r".getBytes(StandardCharsets.ISO_8859_1),
                "  é".getBytes(StandardCharsets.UTF_8)));

        Assertions.assertEquals("a,ß,é", properties.getProperty("list"));
    }

    @Test
    public void load_unicodeEscapesStillWork() throws IOException {
        Assertions.assertEquals("Straße", load("key=Stra\\u00dfe".getBytes(StandardCharsets.US_ASCII)).getProperty("key"));
    }

    @Test
    public void propertiesFactoryBean_warningNamesTheFilePath(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("domibus.properties");
        Files.write(file, CONTENT.getBytes(StandardCharsets.ISO_8859_1));
        PropertiesFactoryBean factoryBean = PropertiesFileDecoder.newPropertiesFactoryBean();
        factoryBean.setSingleton(false);
        factoryBean.setLocation(new FileSystemResource(file));

        List<String> warnings = warningsOf(factoryBean::getObject);

        Assertions.assertEquals(1, warnings.size(), warnings::toString);
        Assertions.assertTrue(warnings.get(0).contains(file.toAbsolutePath().toString()), warnings.get(0));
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

    @Test
    public void propertiesFactoryBean_logsWhenThereIsNoLocation() throws IOException {
        PropertiesFactoryBean withoutLocations = PropertiesFileDecoder.newPropertiesFactoryBean();
        withoutLocations.setSingleton(false);
        PropertiesFactoryBean withEmptyLocations = PropertiesFileDecoder.newPropertiesFactoryBean();
        withEmptyLocations.setSingleton(false);
        withEmptyLocations.setLocations();

        for (PropertiesFactoryBean factoryBean : List.of(withoutLocations, withEmptyLocations)) {
            List<ILoggingEvent> events = eventsOf(() -> Assertions.assertTrue(factoryBean.getObject().isEmpty()));
            Assertions.assertTrue(events.stream().anyMatch(event -> event.getFormattedMessage().equals("No properties file to load")), events::toString);
        }
    }

    @Test
    public void propertiesFactoryBean_logsTheWholeExceptionOfAnIgnoredMissingLocation() throws IOException {
        PropertiesFactoryBean ignoring = PropertiesFileDecoder.newPropertiesFactoryBean();
        ignoring.setSingleton(false);
        ignoring.setIgnoreResourceNotFound(true);
        ignoring.setLocation(new ClassPathResource("config/does-not-exist.properties"));

        List<ILoggingEvent> events = eventsOf(ignoring::getObject);

        ILoggingEvent notFound = events.stream()
                .filter(event -> event.getFormattedMessage().startsWith("Properties file [class path resource [config/does-not-exist.properties]] not found"))
                .findFirst().orElseThrow(() -> new AssertionError(events.toString()));
        Assertions.assertNotNull(notFound.getThrowableProxy());
        Assertions.assertEquals(FileNotFoundException.class.getName(), notFound.getThrowableProxy().getClassName());
    }

    private static List<String> decodeLines(byte[] content) throws IOException {
        return PropertiesFileDecoder.decodeLines(new ByteArrayInputStream(content), SOURCE);
    }

    private static Properties load(byte[] content) throws IOException {
        return PropertiesFileDecoder.load(new ByteArrayInputStream(content), SOURCE);
    }

    private interface Action {
        void run() throws IOException;
    }

    private static List<String> warningsOf(Action action) throws IOException {
        return eventsOf(action).stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.toList());
    }

    private static List<ILoggingEvent> eventsOf(Action action) throws IOException {
        Logger logger = (Logger) LoggerFactory.getLogger(PropertiesFileDecoder.class);
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
            logger.setLevel(previousLevel);
        }
        return appender.list;
    }

    private static byte[] withBom(byte[] content) {
        return concat(UTF_8_BOM, content);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            result.writeBytes(part);
        }
        return result.toByteArray();
    }
}
