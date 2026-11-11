package eu.domibus.ext.delegate.services.crypto;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.ext.exceptions.CryptoExtException;
import eu.domibus.ext.services.SecurityProviderExtService;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;

/**
 * Exposes core provider selection to extensions and translates crypto failures.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Service
public class SecurityProviderServiceDelegate implements SecurityProviderExtService {
    private final SecurityProviderService securityProviderService;

    /** Uses the core service for plugin operations without duplicating provider policy. */
    public SecurityProviderServiceDelegate(SecurityProviderService securityProviderService) {
        this.securityProviderService = securityProviderService;
    }

    @Override
    public boolean isBouncyCastleSelectionForced() {
        return securityProviderService.isBouncyCastleSelectionForced();
    }

    @Override
    public Provider getProvider() {
        try {
            return securityProviderService.getProvider();
        } catch (CryptoException e) {
            throw new CryptoExtException(e);
        }
    }

    @Override
    public MessageDigest sha256() {
        try {
            return securityProviderService.sha256();
        } catch (CryptoException e) {
            throw new CryptoExtException(e);
        }
    }

    @Override
    public CertificateFactory certificateFactory(String type) {
        try {
            return securityProviderService.certificateFactory(type);
        } catch (CertificateException | CryptoException e) {
            throw new CryptoExtException(e);
        }
    }

    @Override
    public SecureRandom newSecureRandom() {
        try {
            return securityProviderService.newSecureRandom();
        } catch (CryptoException e) {
            throw new CryptoExtException(e);
        }
    }
}
