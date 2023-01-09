package eu.domibus.core.util;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.ChainCertificateInvalidException;
import eu.domibus.common.model.configuration.AsymmetricSignatureAlgorithm;
import eu.domibus.common.model.configuration.SecurityProfile;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Component;

import java.security.KeyStore;
import java.security.KeyStoreException;
import java.util.Enumeration;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;


/**
 * Provides functionality for security certificates configuration
 *
 * @author Lucian FURCA
 * @since 5.1
 */
@Component
public class SecurityUtilImpl {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SecurityUtilImpl.class);

    protected final MultiDomainCryptoService multiDomainCertificateProvider;

    protected final DomainContextProvider domainProvider;

    protected final DomibusPropertyProvider domibusPropertyProvider;

    protected final CertificateService certificateService;

    public SecurityUtilImpl(MultiDomainCryptoService multiDomainCertificateProvider, DomainContextProvider domainProvider, DomibusPropertyProvider domibusPropertyProvider, CertificateService certificateService) {
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domainProvider = domainProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.certificateService = certificateService;
    }

    public String getSecurityAlgorithm(SecurityProfile profile) {

        if (profile == null) {
            LOG.info("No security profile was specified so the default RSA_SHA256 algorithm is used.");
            return AsymmetricSignatureAlgorithm.RSA_SHA256.getAlgorithm();
        }

        return profile.getAlgorithm();
    }

    public boolean areKeystoresIdentical(KeyStore store1, KeyStore store2) {
        if (store1 == null && store2 == null) {
            LOG.debug("Identical keystores: both are null");
            return true;
        }
        if (store1 == null || store2 == null) {
            LOG.debug("Different keystores: [{}] vs [{}]", store1, store2);
            return false;
        }
        try {
            if (store1.size() != store2.size()) {
                LOG.debug("Different keystores: [{}] vs [{}] entries", store1.size(), store2.size());
                return false;
            }
            final Enumeration<String> aliases = store1.aliases();
            while (aliases.hasMoreElements()) {
                final String alias = aliases.nextElement();
                if (!store2.containsAlias(alias)) {
                    LOG.debug("Different keystores: [{}] alias is not found in both", alias);
                    return false;
                }
                if (!store1.getCertificate(alias).equals(store2.getCertificate(alias))) {
                    LOG.debug("Different keystores: [{}] certificate is different", alias);
                    return false;
                }
            }
            return true;
        } catch (KeyStoreException e) {
            throw new DomibusCertificateException("Invalid keystore", e);
        }
    }

    /**
     * Verifies that all the certificate aliases defined in the domibus.properties of the current domain are present in the certificate chain of the truststore
     *
     * @param trustStore the trustStore against which the certificate is checked
     * @throws ChainCertificateInvalidException the certificate chain is invalid
     * @throws DomibusCertificateException in case the certificate corresponding to the alias is not found in the certificate chain
     */
    public void verifyCertificatesChainForAllDefinedAliases(KeyStore trustStore) throws ChainCertificateInvalidException, DomibusCertificateException {
        Domain domain = domainProvider.getCurrentDomain();

        try {
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS));
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_RSA_ALIAS));
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_RSA_ALIAS));
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_RSA_SIGN_ALIAS));
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_RSA_DECRYPT_ALIAS));
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_ECC_ALIAS));
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_ECC_SIGN_ALIAS));
            verifyCertificateChainForAlias(trustStore, domibusPropertyProvider.getProperty(domain, DOMIBUS_SECURITY_KEY_PRIVATE_ECC_DECRYPT_ALIAS));
        } catch (DomibusCertificateException | ChainCertificateInvalidException e) {
            String chainExceptionMessage = "At least one of the certificates has an invalid chain";
            LOG.error(chainExceptionMessage);
            throw new ChainCertificateInvalidException(DomibusCoreErrorCode.DOM_001, chainExceptionMessage, e);
        }
    }

    /**
     * Verify that the certificates for all aliases defined in domibus.properties of the current domain are present in the certificate chain
     *
     * @param trustStore the trustStore against which the certificate is checked
     * @param alias      the alias of the certificate that is verified
     * @throws ChainCertificateInvalidException the certificate chain is invalid
     * @throws DomibusCertificateException signals that an exception was thrown when retrieving the certificate chain from the store or the alias was not found in the chain
     */
    public void verifyCertificateChainForAlias(KeyStore trustStore, String alias) throws ChainCertificateInvalidException, DomibusCertificateException {
        if (alias == null) {
            return;
        }

        String chainExceptionMessage = "certificate for alias [" + alias + "] is not valid or it has been revoked";
        try {
            boolean certificateChainValid = certificateService.isCertificateChainValid(trustStore, alias);
            if (!certificateChainValid) {
                throw new ChainCertificateInvalidException(DomibusCoreErrorCode.DOM_001, chainExceptionMessage);
            }
            LOG.info("Receiver certificate exists and is valid [{}]", alias);
        } catch (DomibusCertificateException e) {
            LOG.error(chainExceptionMessage);
            throw new ChainCertificateInvalidException(DomibusCoreErrorCode.DOM_001, chainExceptionMessage, e);
        }
    }
}
