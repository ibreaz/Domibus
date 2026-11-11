package eu.domibus.core.util;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.commons.codec.digest.DigestUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE;

/**
 * Provider selection shared by Domibus and its bundled plugins. The global
 * BC force option controls the new selections for AS4 and other operations; it defaults to false.
 * Read the global setting through DomibusPropertyProvider so Domibus property
 * resolution and defaults apply. The property dependency is lazy because property
 * decryption depends on EncryptionUtil, which uses this service.
 * This bean never registers or reorders providers, and cannot redirect lookups
 * made internally by another provider or library. A change requires a restart.
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Service("securityProviderService")
public class SecurityProviderServiceImpl implements SecurityProviderService {

    private final DomibusPropertyProvider domibusPropertyProvider;

    /** Defers property-service resolution to avoid the constructor cycle through password decryption. */
    public SecurityProviderServiceImpl(@Lazy DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    /** Reads the global force flag using Domibus property resolution and its default. */
    @Override
    public boolean isBouncyCastleSelectionForced() {
        return Boolean.TRUE.equals(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE));
    }

    /** Resolve BC only on paths that explicitly require it. */
    @Override
    public Provider getProvider() {
        Provider provider = Security.getProvider(PROVIDER_NAME);
        if (provider == null) {
            throw new CryptoException("Bouncy Castle provider BC is not registered");
        }
        return provider;
    }

    /** Selects a digest provider while leaving checked algorithm failures to the caller. */
    @Override
    public MessageDigest messageDigest(String algorithm) throws NoSuchAlgorithmException {
        return isBouncyCastleSelectionForced() ? MessageDigest.getInstance(algorithm, getProvider())
                : MessageDigest.getInstance(algorithm);
    }

    /** Uses the shared digest factory and maps algorithm failures to Domibus crypto errors. */
    @Override
    public MessageDigest sha256() {
        try {
            return messageDigest("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new CryptoException("Could not initialize SHA-256 digest", e);
        }
    }

    /** Hashes UTF-8 text with a fresh digest selected by the shared provider policy. */
    @Override
    public String sha256Hex(String content) {
        MessageDigest messageDigest = sha256();
        return new DigestUtils(messageDigest).digestAsHex(content);
    }

    /** Hashes bytes with a fresh digest selected by the shared provider policy. */
    @Override
    public String sha256Hex(byte[] content) {
        MessageDigest messageDigest = sha256();
        return new DigestUtils(messageDigest).digestAsHex(content);
    }

    /** Consumes the stream without closing it and propagates read failures to its owner. */
    @Override
    public String sha256Hex(InputStream content) throws IOException {
        MessageDigest messageDigest = sha256();
        return new DigestUtils(messageDigest).digestAsHex(content);
    }

    @Override
    public CertificateFactory certificateFactory(String type) throws CertificateException {
        return isBouncyCastleSelectionForced() ? CertificateFactory.getInstance(type, getProvider()) : CertificateFactory.getInstance(type);
    }

    @Override
    public SecureRandom newSecureRandom() {
        if (!isBouncyCastleSelectionForced()) {
            return new SecureRandom();
        }
        try {
            // Select BC's general-purpose generator explicitly. Service enumeration
            // order can otherwise select its separate NONCEANDIV generator.
            return SecureRandom.getInstance("DEFAULT", getProvider());
        } catch (NoSuchAlgorithmException e) {
            throw new CryptoException("BC does not support its DEFAULT SecureRandom", e);
        }
    }
}
