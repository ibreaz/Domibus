package eu.domibus.api.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;

/**
 * Provider selection for Domibus application operations.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public interface SecurityProviderService {
    String PROVIDER_NAME = "BC";

    /** Whether BC selection is forced for the covered Domibus operations. */
    boolean isBouncyCastleSelectionForced();

    /** Resolve registered BC for a path that explicitly requires it. */
    Provider getProvider();

    /**
     * Creates a digest using BC when forced, otherwise normal JCA selection.
     * Exposes algorithm failures so callers can retain their domain-specific error handling.
     *
     * @param algorithm JCA digest algorithm name
     * @return a new digest instance owned by the caller
     * @throws NoSuchAlgorithmException if the selected provider cannot supply the algorithm
     * @throws CryptoException if BC is required but not registered
     */
    MessageDigest messageDigest(String algorithm) throws NoSuchAlgorithmException;

    /** Create a SHA-256 digest using BC when forced, otherwise normal JCA selection. */
    MessageDigest sha256();

    /**
     * Hashes non-null text as UTF-8 and returns lowercase SHA-256 hex using the configured provider.
     * @throws CryptoException if the selected provider cannot supply SHA-256
     */
    String sha256Hex(String content);

    /**
     * Hashes non-null bytes and returns lowercase SHA-256 hex using the configured provider.
     * @throws CryptoException if the selected provider cannot supply SHA-256
     */
    String sha256Hex(byte[] content);

    /**
     * Hashes a non-null stream from its current position to EOF and returns lowercase SHA-256 hex.
     * Uses the configured provider; the caller owns and closes the stream, including on failure.
     * @throws IOException if reading the stream fails
     * @throws CryptoException if the selected provider cannot supply SHA-256
     */
    String sha256Hex(InputStream content) throws IOException;

    /** Create a certificate parser using BC when forced, otherwise normal JCA selection. */
    CertificateFactory certificateFactory(String type) throws CertificateException;

    /** Create a random source using BC when forced, otherwise the JDK default. */
    SecureRandom newSecureRandom();
}
