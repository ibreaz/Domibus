package eu.domibus.ext.services;

import java.security.MessageDigest;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.CertificateFactory;

/**
 * Allows extensions and plugins to use Domibus provider selection. The global
 * domibus.security.provider.bouncyCastle.force option defaults to false.
 * These operations do not register or reorder JVM security providers.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public interface SecurityProviderExtService {
    /** Whether BC selection is forced for the covered Domibus operations. */
    boolean isBouncyCastleSelectionForced();

    /** Resolve registered BC for a path that explicitly requires it. */
    Provider getProvider();

    /** Create a SHA-256 digest using BC when forced, otherwise normal JCA selection. */
    MessageDigest sha256();

    /** Create a certificate parser using BC when forced, otherwise normal JCA selection. */
    CertificateFactory certificateFactory(String type);

    /** Create a random source using BC when forced, otherwise the JDK default. */
    SecureRandom newSecureRandom();
}
