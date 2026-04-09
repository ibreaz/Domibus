package eu.domibus.core.payload;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.proxy.DomibusProxy;
import eu.domibus.api.proxy.DomibusProxyService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.annotation.PreDestroy;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_CONNECT_TIMEOUT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_READ_TIMEOUT;

/**
 * HTTP/HTTPS client logic for downloading external payloads.
 * 
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class ExternalHttpPayloadClient {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ExternalHttpPayloadClient.class);
    private static final int DEFAULT_CONNECT_TIMEOUT = 30000;
    private static final int DEFAULT_READ_TIMEOUT = 60000;

    private final DomibusPropertyProvider domibusPropertyProvider;
    private final DomainContextProvider domainContextProvider;
    private final DomibusProxyService domibusProxyService;
    private final CloseableHttpClient httpClient;

    public ExternalHttpPayloadClient(DomibusPropertyProvider domibusPropertyProvider,
                                     DomainContextProvider domainContextProvider,
                                     DomibusProxyService domibusProxyService) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainContextProvider = domainContextProvider;
        this.domibusProxyService = domibusProxyService;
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

    public InputStream getHttpStream(String url) throws IOException {
        LOG.debug("Opening HTTP stream from URL=[{}]", url);

        int connectTimeout = getConfiguredTimeout(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_CONNECT_TIMEOUT, DEFAULT_CONNECT_TIMEOUT);
        int readTimeout = getConfiguredTimeout(DOMIBUS_PAYLOAD_ASYNC_DOWNLOAD_READ_TIMEOUT, DEFAULT_READ_TIMEOUT);

        HttpGet httpGet = new HttpGet(url);
        org.apache.http.client.config.RequestConfig.Builder requestConfigBuilder = org.apache.http.client.config.RequestConfig.custom()
                .setConnectTimeout(connectTimeout)
                .setSocketTimeout(readTimeout)
                .setConnectionRequestTimeout(connectTimeout);

        HttpClientContext httpContext = HttpClientContext.create();
        configureProxy(url, requestConfigBuilder, httpContext);

        httpGet.setConfig(requestConfigBuilder.build());
        CloseableHttpResponse response = httpClient.execute(httpGet, httpContext);

        int statusCode = response.getStatusLine().getStatusCode();
        if (statusCode >= 200 && statusCode < 300) {
            return new AutoCloseableHttpInputStream(response.getEntity().getContent(), response);
        }

        try {
            response.close();
        } catch (Exception e) {
            LOG.warn("Error closing HTTP resources after error status", e);
        }
        throw new IOException("HTTP error " + statusCode + ": " + response.getStatusLine().getReasonPhrase() + " for URL: " + url);
    }

    protected void configureProxy(String url,
                                  org.apache.http.client.config.RequestConfig.Builder requestConfigBuilder,
                                  HttpClientContext httpContext) {
        if (BooleanUtils.isNotTrue(domibusProxyService.useProxy())) {
            return;
        }

        DomibusProxy proxy = domibusProxyService.getDomibusProxy();
        if (proxy == null || StringUtils.isBlank(proxy.getHttpProxyHost()) || proxy.getHttpProxyPort() == null) {
            return;
        }

        if (isNonProxyHost(url, proxy.getNonProxyHosts())) {
            LOG.debug("Target URL [{}] matches nonProxyHosts, skipping proxy", url);
            return;
        }

        requestConfigBuilder.setProxy(new HttpHost(proxy.getHttpProxyHost(), proxy.getHttpProxyPort()));

        if (BooleanUtils.isTrue(domibusProxyService.isProxyUserSet())) {
            CredentialsProvider credsProvider = new BasicCredentialsProvider();
            credsProvider.setCredentials(
                    new AuthScope(proxy.getHttpProxyHost(), proxy.getHttpProxyPort()),
                    new UsernamePasswordCredentials(proxy.getHttpProxyUser(), proxy.getHttpProxyPassword()));
            httpContext.setCredentialsProvider(credsProvider);
        }
    }

    protected boolean isNonProxyHost(String url, String nonProxyHosts) {
        if (StringUtils.isBlank(nonProxyHosts)) {
            return false;
        }
        try {
            String targetHost = new URL(url).getHost();
            if (StringUtils.isBlank(targetHost)) {
                return false;
            }
            String[] patterns = nonProxyHosts.split("\\|");
            for (String pattern : patterns) {
                String trimmed = StringUtils.trimToEmpty(pattern);
                if (trimmed.isEmpty()) {
                    continue;
                }
                String regex = trimmed.replace(".", "\\.").replace("*", ".*");
                if (targetHost.matches("(?i)^" + regex + "$")) {
                    return true;
                }
            }
        } catch (Exception e) {
            LOG.warn("Could not evaluate nonProxyHosts [{}] for URL [{}]", nonProxyHosts, url, e);
        }
        return false;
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
        } catch (Exception e) {
            LOG.warn("Invalid or missing value for property [{}], using default [{}]", propertyName, defaultValue, e);
            return defaultValue;
        }
    }
}
