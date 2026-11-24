package eu.domibus.core.property;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.config.PropertiesFactoryBean;
import org.springframework.core.io.Resource;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * Reads properties files line by line: each line as UTF-8, or as ISO-8859-1 if that line is not valid UTF-8.
 * A line in one encoding therefore never changes how the other lines are read.
 *
 * @since 6.0
 */
public final class PropertiesFileDecoder {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertiesFileDecoder.class);

    private static final String UNKNOWN_SOURCE = "unknown";

    private static final String COMMENT = "comment";

    private static final String UNKNOWN_PROPERTY = "unknown";

    private PropertiesFileDecoder() {
    }

    /**
     * @param source the file name, for the logs
     * @return the lines, without their line terminators ('\n', '\r' or "\r\n", as for {@link Properties#load(java.io.Reader)})
     */
    public static List<String> decodeLines(InputStream inputStream, String source) throws IOException {
        final String sourceName = StringUtils.defaultIfBlank(source, UNKNOWN_SOURCE);
        // skips the UTF-8 byte order mark, if any
        BOMInputStream bomInputStream = BOMInputStream.builder().setInputStream(inputStream).get();
        byte[] content = bomInputStream.readAllBytes();
        if (bomInputStream.hasBOM()) {
            LOG.debug("Removed the UTF-8 byte order mark at the start of the properties file [{}]", sourceName);
        }
        // ISO-8859-1 maps each byte to one character: each line can be turned back into its bytes to be decoded as UTF-8
        List<String> lines = new String(content, StandardCharsets.ISO_8859_1).lines()
                .collect(Collectors.toCollection(ArrayList::new));

        // reports the invalid input (the decoders of String replace it)
        CharsetDecoder utf8Decoder = StandardCharsets.UTF_8.newDecoder();
        List<String> iso88591Lines = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            try {
                lines.set(i, utf8Decoder.decode(ByteBuffer.wrap(lines.get(i).getBytes(StandardCharsets.ISO_8859_1))).toString());
            } catch (CharacterCodingException e) {
                // the line stays read as ISO-8859-1; its content is not logged: it may be a password
                LOG.debug("Line [{}] of the properties file [{}] is not valid UTF-8: it is read as ISO-8859-1", i + 1, sourceName, e);
                iso88591Lines.add((i + 1) + " (" + describeLine(lines, i) + ")");
            }
        }

        if (iso88591Lines.isEmpty()) {
            LOG.debug("Read the [{}] lines of the properties file [{}] as UTF-8", lines.size(), sourceName);
        } else {
            LOG.warn("The properties file [{}] is not valid UTF-8 on the lines {}: these lines are read as ISO-8859-1. " +
                            "Save the file as UTF-8 to make sure all the special characters are read correctly.",
                    sourceName, iso88591Lines);
        }
        return lines;
    }

    public static Properties load(InputStream inputStream, String source) throws IOException {
        Properties properties = new Properties();
        properties.load(new StringReader(String.join("\n", decodeLines(inputStream, source))));
        return properties;
    }

    /**
     * The file encoding and properties persister of the returned bean are ignored.
     */
    public static PropertiesFactoryBean newPropertiesFactoryBean() {
        return new DecodingPropertiesFactoryBean();
    }

    /**
     * "comment", "property [name]" or "unknown", the name being found by {@link Properties#load(java.io.Reader)}
     * from the start of the property (a line ending with an odd number of backslashes continues on the next line).
     * A name without value is not logged: such a line may be a part of a value, like a password split on two lines.
     */
    static String describeLine(List<String> lines, int index) {
        int start = index;
        while (start > 0 && continuesOnNextLine(lines.get(start - 1))) {
            start--;
        }
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(String.join("\n", lines.subList(start, index + 1))));
        } catch (IOException | IllegalArgumentException e) {
            // e.g. a malformed unicode escape (a Windows path); the exception message does not contain the line content
            LOG.trace("Could not find the property of line [{}]", index + 1, e);
            return UNKNOWN_PROPERTY;
        }
        return properties.stringPropertyNames().stream().findFirst()
                .map(name -> StringUtils.isEmpty(properties.getProperty(name)) ? UNKNOWN_PROPERTY : "property [" + name + "]")
                .orElse(COMMENT);
    }

    private static boolean continuesOnNextLine(String line) {
        return (line.length() - StringUtils.stripEnd(line, "\\").length()) % 2 == 1;
    }

    /**
     * Copy of {@code PropertiesLoaderSupport#loadProperties} passing each file name to the decoder (its locations are private).
     */
    static class DecodingPropertiesFactoryBean extends PropertiesFactoryBean {

        private Resource[] locations;

        private boolean ignoreResourceNotFound;

        @Override
        public void setLocation(Resource location) {
            super.setLocation(location);
            this.locations = new Resource[]{location};
        }

        @Override
        public void setLocations(Resource... locations) {
            super.setLocations(locations);
            this.locations = locations;
        }

        @Override
        public void setIgnoreResourceNotFound(boolean ignoreResourceNotFound) {
            super.setIgnoreResourceNotFound(ignoreResourceNotFound);
            this.ignoreResourceNotFound = ignoreResourceNotFound;
        }

        @Override
        protected void loadProperties(Properties props) throws IOException {
            if (ArrayUtils.isEmpty(locations)) {
                LOG.debug("No properties file to load");
                return;
            }
            for (Resource location : locations) {
                try (InputStream inputStream = location.getInputStream()) {
                    if (StringUtils.endsWithIgnoreCase(location.getFilename(), ".xml")) {
                        LOG.debug("Loading the XML properties file [{}]", location);
                        props.loadFromXML(inputStream);
                    } else {
                        LOG.debug("Loading the properties file [{}]", location);
                        props.putAll(load(inputStream, location.getDescription()));
                    }
                } catch (FileNotFoundException | UnknownHostException | SocketException ex) {
                    if (!ignoreResourceNotFound) {
                        throw ex;
                    }
                    LOG.debug("Properties file [{}] not found: it is ignored", location, ex);
                }
            }
        }
    }
}
