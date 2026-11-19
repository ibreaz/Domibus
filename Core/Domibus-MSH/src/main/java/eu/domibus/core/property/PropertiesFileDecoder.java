package eu.domibus.core.property;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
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
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Reads properties files as UTF-8, or the whole file as ISO-8859-1 if it is not valid UTF-8 (like {@link java.util.PropertyResourceBundle}).
 *
 * @since 6.0
 */
public final class PropertiesFileDecoder {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertiesFileDecoder.class);

    private static final String UTF_8_BOM = "﻿";

    private static final String UTF_8_BOM_AS_ISO_8859_1 = "ï»¿";

    private static final String UNKNOWN_SOURCE = "unknown";

    private PropertiesFileDecoder() {
    }

    public static String decode(byte[] content, String source) {
        if (content == null || content.length == 0) {
            return "";
        }
        int invalidOffset = invalidUtf8Offset(content);
        if (invalidOffset < 0) {
            return StringUtils.removeStart(new String(content, StandardCharsets.UTF_8), UTF_8_BOM);
        }
        // the line content is not logged: it may be a password
        LOG.warn("The properties file [{}] is not valid UTF-8 (first invalid byte on line [{}]): the whole file is read as ISO-8859-1. " +
                        "Save the file as UTF-8 to make sure all the special characters are read correctly.",
                StringUtils.defaultIfBlank(source, UNKNOWN_SOURCE), lineNumber(content, invalidOffset));
        return StringUtils.removeStart(new String(content, StandardCharsets.ISO_8859_1), UTF_8_BOM_AS_ISO_8859_1);
    }

    public static String decode(InputStream inputStream, String source) throws IOException {
        return decode(inputStream.readAllBytes(), source);
    }

    public static Properties load(InputStream inputStream, String source) throws IOException {
        Properties properties = new Properties();
        load(properties, inputStream, source);
        return properties;
    }

    private static void load(Properties properties, InputStream inputStream, String source) throws IOException {
        try (StringReader reader = new StringReader(decode(inputStream, source))) {
            properties.load(reader);
        }
    }

    /**
     * The file encoding and properties persister of the returned bean are ignored.
     */
    public static PropertiesFactoryBean newPropertiesFactoryBean() {
        return new DecodingPropertiesFactoryBean();
    }

    static int invalidUtf8Offset(byte[] content) {
        ByteBuffer buffer = ByteBuffer.wrap(content);
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(buffer);
            return -1;
        } catch (CharacterCodingException e) {
            // the decoder stops at the malformed sequence
            return buffer.position();
        }
    }

    static int lineNumber(byte[] content, int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < content.length; i++) {
            if (content[i] == '\n') {
                line++;
            }
        }
        return line;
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
            if (locations == null) {
                return;
            }
            for (Resource location : locations) {
                LOG.trace("Loading properties file from [{}]", location);
                try (InputStream inputStream = location.getInputStream()) {
                    if (StringUtils.endsWithIgnoreCase(location.getFilename(), ".xml")) {
                        props.loadFromXML(inputStream);
                    } else {
                        load(props, inputStream, location.getDescription());
                    }
                } catch (FileNotFoundException | UnknownHostException | SocketException ex) {
                    if (!ignoreResourceNotFound) {
                        throw ex;
                    }
                    LOG.debug("Properties resource not found: [{}]", ex.getMessage());
                }
            }
        }
    }
}
