package eu.domibus.core.payload;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.annotation.PreDestroy;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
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
    private final CloseableHttpClient httpClient;

    public ExternalPayloadStreamProvider(DomibusPropertyProvider domibusPropertyProvider,
                                         DomainContextProvider domainContextProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainContextProvider = domainContextProvider;
        this.httpClient = HttpClients.createDefault();
    }

    @PreDestroy
    void closeHttpClient() {
        try {
            httpClient.close();
        } catch (IOException e) {
            LOG.warn("Error closing shared HTTP client", e);
        }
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
                return getHttpStream(sourceUrl);
            case PROTOCOL_FTP:
                return getFtpStream(url);
            default:
                throw new IllegalArgumentException("Unsupported URL protocol: " + protocol + ". Only " +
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

    private InputStream getHttpStream(String url) throws IOException {
        LOG.debug("Opening HTTP stream from URL=[{}]", url);

        int connectTimeout = getConfiguredTimeout(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_CONNECT_TIMEOUT, DEFAULT_CONNECT_TIMEOUT);
        int readTimeout = getConfiguredTimeout(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_READ_TIMEOUT, DEFAULT_READ_TIMEOUT);

        HttpGet httpGet = new HttpGet(url);
        httpGet.setConfig(org.apache.http.client.config.RequestConfig.custom()
                .setConnectTimeout(connectTimeout)
                .setSocketTimeout(readTimeout)
                .setConnectionRequestTimeout(connectTimeout)
                .build());
        CloseableHttpResponse response = httpClient.execute(httpGet);

        int statusCode = response.getStatusLine().getStatusCode();
        if (statusCode >= 200 && statusCode < 300) {
            // Wrap the entity content stream to ensure the HTTP response is closed when stream is closed
            return new AutoCloseableHttpInputStream(response.getEntity().getContent(), response);
        }

        // Close immediately on error
        try {
            response.close();
        } catch (Exception e) {
            LOG.warn("Error closing HTTP resources after error status", e);
        }
        throw new IOException("HTTP error " + statusCode + ": " + response.getStatusLine().getReasonPhrase() + " for URL: " + url);
    }

    private int getConfiguredTimeout(String propertyName, int defaultValue) {
        Domain domain = domainContextProvider.getCurrentDomain();
        String configured = null;
        try {
            configured = domain != null
                    ? domibusPropertyProvider.getProperty(domain, propertyName)
                    : domibusPropertyProvider.getProperty(propertyName);
        } catch (Exception e) {
            LOG.warn("Could not read property [{}], using default [{}]", propertyName, defaultValue, e);
            return defaultValue;
        }

        try {
            int value = Integer.parseInt(configured);
            if (value > 0) {
                return value;
            }
        } catch (Exception e) {
            LOG.warn("Invalid value [{}] for property [{}], using default [{}]", configured, propertyName, defaultValue);
            return defaultValue;
        }

        LOG.warn("Non-positive value [{}] for property [{}], using default [{}]", configured, propertyName, defaultValue);
        return defaultValue;
    }

    /**
     * Wrapper to close HTTP resources when the stream is closed.
     */
    private static class AutoCloseableHttpInputStream extends java.io.FilterInputStream {
        private final CloseableHttpResponse response;

        protected AutoCloseableHttpInputStream(InputStream in, CloseableHttpResponse response) {
            super(in);
            this.response = response;
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                if (response != null) {
                    try {
                        response.close();
                    } catch (Exception e) {
                        // ignore
                    }
                }
            }
        }
    }
}
