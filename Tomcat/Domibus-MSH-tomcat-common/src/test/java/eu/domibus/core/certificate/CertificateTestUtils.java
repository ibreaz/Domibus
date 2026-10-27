package eu.domibus.core.certificate;

import eu.domibus.api.crypto.SameResourceCryptoException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.io.IOUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;

import static eu.domibus.core.crypto.MultiDomainCryptoServiceImpl.DOMIBUS_TRUSTSTORE_NAME;

/**
 * Utility methods class used in tests that need to work with certificates
 *
 * @author Ion Perpegel
 * @since 4.1
 */
@Service
public class CertificateTestUtils {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(CertificateTestUtils.class);

    @Autowired
    CertificateHelper certificateHelper;

    @Autowired
    MultiDomainCryptoService multiDomainCryptoService;

    public void resetTruststore(String truststoreClasspath, String password) throws IOException {
        Domain domain = DomainService.DEFAULT_DOMAIN;
        final InputStream resourceAsStream = this.getClass().getClassLoader().getResourceAsStream(truststoreClasspath);
        final byte[] truststoreBytes = IOUtils.toByteArray(resourceAsStream);
        KeyStoreContentInfo storeInfo = certificateHelper.createStoreContentInfo(DOMIBUS_TRUSTSTORE_NAME, "gateway_truststore.p12", truststoreBytes, password, false);
        try {
            multiDomainCryptoService.replaceTrustStore(domain, storeInfo);
        } catch (SameResourceCryptoException e) {
            LOG.debug(e.getMessage(), e);
        }
    }
}
