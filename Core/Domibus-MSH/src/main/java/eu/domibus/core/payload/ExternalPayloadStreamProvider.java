package eu.domibus.core.payload;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.payload.DomibusPayloadException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_CONNECT_TIMEOUT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_READ_TIMEOUT;

/**
 * Provides input streams for external payload references.
 * 
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class ExternalPayloadStreamProvider {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ExternalPayloadStreamProvider.class);

    private static final String PROTOCOL_FILE = "file";
    private static final String PROTOCOL_HTTP = "http";
    private static final String PROTOCOL_HTTPS = "https";
    private static final String PROTOCOL_FTP = "ftp";
    private static final int DEFAULT_CONNECT_TIMEOUT = 30000;
    private static final int DEFAULT_READ_TIMEOUT = 60000;

    private final DomibusPropertyProvider domibusPropertyProvider;
    private final DomainContextProvider domainContextProvider;
    private final ExternalHttpPayloadClient externalHttpPayloadClient;

    public ExternalPayloadStreamProvider(DomibusPropertyProvider domibusPropertyProvider,
                                         DomainContextProvider domainContextProvider,
                                         ExternalHttpPayloadClient externalHttpPayloadClient) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainContextProvider = domainContextProvider;
        this.externalHttpPayloadClient = externalHttpPayloadClient;
    }

    /**
     * Get InputStream from URL - supports file://, http://, https:// and ftp:// schemes.
     */
    public InputStream getDownloadInputStream(String sourceUrl) throws IOException {
        LOG.debug("Getting input stream from URL=[{}]", sourceUrl);

        URL url = new URL(sourceUrl);
        String protocol = url.getProtocol().toLowerCase();

        switch (protocol) {
            case PROTOCOL_FILE:
                return getFileStream(url);
            case PROTOCOL_HTTP:
            case PROTOCOL_HTTPS:
                return externalHttpPayloadClient.getHttpStream(sourceUrl);
            case PROTOCOL_FTP:
                return getFtpStream(url);
            default:
                throw new DomibusPayloadException("Unsupported URL protocol: " + protocol + ". Only " +
                        PROTOCOL_FILE + "://, " + PROTOCOL_HTTP + "://, " + PROTOCOL_HTTPS + ":// and " + PROTOCOL_FTP + ":// are supported.");
        }
    }

    private InputStream getFileStream(URL url) throws IOException {
        LOG.debug("Opening file stream from URL=[{}]", url);
        final Path filePath;
        try {
            // Use URI-based conversion so URL-encoded characters (eg: %20) are decoded properly.
            filePath = Path.of(url.toURI());
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw new IOException("Invalid file URL: " + url, e);
        }

        if (!Files.exists(filePath)) {
            throw new IOException("File not found: " + filePath.toAbsolutePath());
        }

        if (!Files.isReadable(filePath)) {
            throw new IOException("File not readable: " + filePath.toAbsolutePath());
        }

        return Files.newInputStream(filePath);
    }

    private InputStream getFtpStream(URL url) throws IOException {
        LOG.debug("Opening FTP stream from URL=[{}]", url);

        int connectTimeout = getConfiguredTimeout(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_CONNECT_TIMEOUT, DEFAULT_CONNECT_TIMEOUT);
        int readTimeout = getConfiguredTimeout(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_READ_TIMEOUT, DEFAULT_READ_TIMEOUT);

        java.net.URLConnection urlConnection = url.openConnection();
        urlConnection.setConnectTimeout(connectTimeout);
        urlConnection.setReadTimeout(readTimeout);

        return urlConnection.getInputStream();
    }

    private int getConfiguredTimeout(String propertyName, int defaultValue) {
        Domain domain = domainContextProvider.getCurrentDomain();
        try {
            if (domain == null) {
                Integer value = domibusPropertyProvider.getIntegerProperty(propertyName);
                if (value != null && value > 0) {
                    return value;
                }
                LOG.warn("Non-positive value [{}] for property [{}], using default [{}]", value, propertyName, defaultValue);
                return defaultValue;
            }

            String configured = domibusPropertyProvider.getProperty(domain, propertyName);
            int value = Integer.parseInt(configured);
            if (value > 0) {
                return value;
            }

            LOG.warn("Non-positive value [{}] for property [{}], using default [{}]", configured, propertyName, defaultValue);
            return defaultValue;
        } catch (NumberFormatException e) {
            LOG.warn("Invalid numeric value for property [{}], using default [{}]", propertyName, defaultValue, e);
            return defaultValue;
        } catch (RuntimeException e) {
            LOG.warn("Invalid or missing value for property [{}], using default [{}]", propertyName, defaultValue, e);
            return defaultValue;
        }
    }

}
