package eu.domibus.core.property;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.io.ByteOrderMark;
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
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads properties files line by line: each line as UTF-8, or as Windows-1252 (ISO-8859-1) if that line is not valid UTF-8.
 * A line in one encoding therefore never changes how the other lines are read.
 * A file starting with a UTF-16 byte order mark is read as UTF-16.
 *
 * @author François Gautier
 * @since 6.0
 */
public final class PropertiesFileDecoder {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertiesFileDecoder.class);

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private static final String UNKNOWN_SOURCE = "unknown";

    private static final String COMMENT = "comment";

    /**
     * The names of the properties of Domibus, its plugins and ActiveMQ, optionally prefixed by a domain code,
     * like "domibus.ui.title.name", "domain1.domibus.ui.title.name" or "wsplugin.mtom.enabled".
     */
    private static final Pattern DOMIBUS_PROPERTY_NAME = Pattern.compile("([\\w-]+\\.)?(domibus|activeMQ|[a-zA-Z]*plugin)\\..+");

    private PropertiesFileDecoder() {
    }

    /**
     * @param source the file name, for the logs
     * @return the lines, without their line terminators ('\n', '\r' or "\r\n", as for {@link Properties#load(java.io.Reader)})
     */
    public static List<String> decodeLines(InputStream inputStream, String source) throws IOException {
        final String sourceName = StringUtils.defaultIfBlank(source, UNKNOWN_SOURCE);
        // skips the byte order mark, if any
        BOMInputStream bomInputStream = BOMInputStream.builder().setInputStream(inputStream)
                .setByteOrderMarks(ByteOrderMark.UTF_8, ByteOrderMark.UTF_16LE, ByteOrderMark.UTF_16BE).get();
        byte[] content = bomInputStream.readAllBytes();
        ByteOrderMark byteOrderMark = bomInputStream.getBOM();
        if (byteOrderMark != null) {
            LOG.debug("Removed the {} byte order mark at the start of the properties file [{}]", byteOrderMark.getCharsetName(), sourceName);
        }
        if (byteOrderMark != null && !ByteOrderMark.UTF_8.equals(byteOrderMark)) {
            // a UTF-16 file (a "Unicode" file of Windows Notepad): its byte order mark gives its encoding
            List<String> lines = new String(content, byteOrderMark.getCharsetName()).lines().collect(Collectors.toCollection(ArrayList::new));
            LOG.debug("Read the [{}] lines of the properties file [{}] as {}", lines.size(), sourceName, byteOrderMark.getCharsetName());
            return lines;
        }
        // ISO-8859-1 maps each byte to one character: each line can be turned back into its bytes to be decoded as UTF-8
        List<String> lines = new String(content, StandardCharsets.ISO_8859_1).lines()
                .collect(Collectors.toCollection(ArrayList::new));

        // reports the invalid input (the decoders of String replace it)
        CharsetDecoder utf8Decoder = StandardCharsets.UTF_8.newDecoder();
        List<String> notUtf8Lines = new ArrayList<>();
        // the first line of the property (or comment) the current line belongs to: a multi-line value is described once
        int propertyStart = 0;
        String propertyDescription = null;
        boolean continued = false;
        for (int i = 0; i < lines.size(); i++) {
            if (!continued) {
                propertyStart = i;
                propertyDescription = null;
            }
            try {
                lines.set(i, utf8Decoder.decode(ByteBuffer.wrap(lines.get(i).getBytes(StandardCharsets.ISO_8859_1))).toString());
            } catch (CharacterCodingException e) {
                // the line content is not logged: it may be a password
                LOG.debug("Line [{}] of the properties file [{}] is not valid UTF-8: it is read as Windows-1252", i + 1, sourceName, e);
                lines.set(i, decodeAsWindows1252(lines.get(i)));
                if (propertyDescription == null) {
                    propertyDescription = describeProperty(lines.get(propertyStart));
                }
                notUtf8Lines.add(propertyDescription.isEmpty() ? String.valueOf(i + 1) : (i + 1) + " (" + propertyDescription + ")");
            }
            continued = continuesOnNextLine(lines.get(i), i == propertyStart);
        }

        if (notUtf8Lines.isEmpty()) {
            LOG.debug("Read the [{}] lines of the properties file [{}] as UTF-8", lines.size(), sourceName);
        } else {
            LOG.warn("The properties file [{}] is not valid UTF-8 on the lines {}: these lines are read as Windows-1252 (ISO-8859-1). " +
                            "Save the file as UTF-8 to make sure all the special characters are read correctly.",
                    sourceName, notUtf8Lines);
        }
        return lines;
    }

    /**
     * Windows-1252 (the "ANSI" encoding of Windows editors) is ISO-8859-1 with characters like € or ’ for the bytes 0x80 to 0x9F,
     * which are invisible control characters in ISO-8859-1. A line with one of the 5 bytes that Windows-1252 does not define
     * stays read as ISO-8859-1.
     *
     * @param iso88591Line the line read as ISO-8859-1
     */
    private static String decodeAsWindows1252(String iso88591Line) {
        try {
            return WINDOWS_1252.newDecoder().decode(ByteBuffer.wrap(iso88591Line.getBytes(StandardCharsets.ISO_8859_1))).toString();
        } catch (CharacterCodingException e) {
            LOG.trace("The line is not valid Windows-1252: it stays read as ISO-8859-1", e);
            return iso88591Line;
        }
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
     * "comment", "property [name]", or "" when the name is not recognized as a Domibus property name: the text before
     * a space or a colon may be a part of a value, like a password split on two lines, so it is not logged.
     *
     * @param firstLine the first line of the property (its name is found by {@link Properties#load(java.io.Reader)})
     */
    static String describeProperty(String firstLine) {
        if (isComment(firstLine)) {
            return COMMENT;
        }
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(firstLine));
        } catch (IOException | IllegalArgumentException e) {
            // e.g. a malformed unicode escape (a Windows path); the exception message does not contain the line content
            LOG.trace("Could not find the name of a property", e);
            return "";
        }
        return properties.stringPropertyNames().stream().findFirst()
                .filter(name -> DOMIBUS_PROPERTY_NAME.matcher(name).matches())
                .map(name -> "property [" + name + "]")
                .orElse("");
    }

    /**
     * A line ending with an odd number of backslashes continues on the next line, unless it is the first line of a comment.
     */
    private static boolean continuesOnNextLine(String line, boolean firstLineOfProperty) {
        if (firstLineOfProperty && isComment(line)) {
            return false;
        }
        return (line.length() - StringUtils.stripEnd(line, "\\").length()) % 2 == 1;
    }

    /**
     * A comment or a blank line, as for {@link Properties#load(java.io.Reader)}.
     */
    private static boolean isComment(String line) {
        String text = StringUtils.stripStart(line, " \t\f");
        return text.isEmpty() || text.charAt(0) == '#' || text.charAt(0) == '!';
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
