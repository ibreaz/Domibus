package eu.domibus.api.crypto;

import java.security.MessageDigest;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;

/**
 * Provider selection for Domibus application operations.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public interface SecurityProviderService {
    String PROVIDER_NAME = "BC";

    /** Whether BC selection is forced for the covered Domibus operations. */
    boolean isBouncyCastleSelectionForced();

    /** Resolve registered BC for a path that explicitly requires it. */
    Provider getProvider();

    /** Create a SHA-256 digest using BC when forced, otherwise normal JCA selection. */
    MessageDigest sha256();

    /** Create a certificate parser using BC when forced, otherwise normal JCA selection. */
    CertificateFactory certificateFactory(String type) throws CertificateException;

    /** Create a random source using BC when forced, otherwise the JDK default. */
    SecureRandom newSecureRandom();
}
