package eu.domibus.core.proxy;

import eu.domibus.api.proxy.DomibusProxy;
import eu.domibus.api.proxy.DomibusProxyService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.CredentialsProvider;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.core5.http.HttpHost;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * @author idragusa
 */
@Component
public class ProxyUtil {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ProxyUtil.class);

    @Autowired
    DomibusProxyService domibusProxyService;

    public HttpHost getConfiguredProxy() {
        if (BooleanUtils.isTrue(domibusProxyService.useProxy())) {
            DomibusProxy domibusProxy = domibusProxyService.getDomibusProxy();
            LOG.debug("Proxy enabled, get configured proxy [{}] [{}]", domibusProxy.getHttpProxyHost(), domibusProxy.getHttpProxyPort());
            return new HttpHost(domibusProxy.getHttpProxyHost(), domibusProxy.getHttpProxyPort());
        }
        LOG.debug("Proxy not enabled, configured proxy is null");
        return null;
    }

    public CredentialsProvider getConfiguredCredentialsProvider() {

        if(domibusProxyService.useProxy() && domibusProxyService.isProxyUserSet()) {
            DomibusProxy domibusProxy = domibusProxyService.getDomibusProxy();
            LOG.debug("Proxy enabled, configure credentials provider for [{}]", domibusProxy.getHttpProxyUser());
            BasicCredentialsProvider credsProvider = new BasicCredentialsProvider();
            credsProvider.setCredentials(new AuthScope(domibusProxy.getHttpProxyHost(), domibusProxy.getHttpProxyPort()),
                    new UsernamePasswordCredentials(domibusProxy.getHttpProxyUser(), domibusProxy.getHttpProxyPassword().toCharArray()));

            return credsProvider;
        }
        LOG.debug("Proxy not enabled, credentials provider is null");
        return null;
    }
}
