package eu.domibus.core.certificate;

import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Test;

import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests that {@link CertificateValidityPeriodFailureFinder} recognizes, in the two ways WSS4J reports it, a certificate
 * that is outside its validity period, and nothing else.
 * <p>
 * The failures are built the way {@code Merlin.verifyTrust} of WSS4J builds them.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
class CertificateValidityPeriodFailureFinderTest {

    private static final String EXPIRED = "NotAfter: Tue Dec 01 16:41:28 UTC 2026";

    private static final String NOT_YET_VALID = "NotBefore: Thu Dec 03 16:41:28 UTC 2026";

    private final CertificateValidityPeriodFailureFinder certificateValidityPeriodFailureFinder = new CertificateValidityPeriodFailureFinder();

    /**
     * The certificate itself is trusted: WSS4J reports a failed check whose cause is what Java reported.
     */
    @Test
    void findsTheExpiryOfACertificateThatIsItselfTrusted() {
        CertificateExpiredException expiry = new CertificateExpiredException(EXPIRED);
        WSSecurityException failure = new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK, expiry, "invalidCert");

        assertSame(expiry, certificateValidityPeriodFailureFinder.findCertificateValidityPeriodFailure(failure));
    }

    /**
     * The certificate is trusted through its issuer: WSS4J reports a general failure whose cause is the failed
     * certificate path, whose own cause is what Java reported.
     */
    @Test
    void findsTheExpiryOfACertificateTrustedThroughItsIssuer() {
        CertificateExpiredException expiry = new CertificateExpiredException(EXPIRED);
        CertPathValidatorException certificatePathFailure = new CertPathValidatorException("validity check failed", expiry);
        WSSecurityException failure = new WSSecurityException(WSSecurityException.ErrorCode.FAILURE, certificatePathFailure, "certpath", new Object[]{certificatePathFailure.getMessage()});

        assertSame(expiry, certificateValidityPeriodFailureFinder.findCertificateValidityPeriodFailure(failure));
    }

    @Test
    void findsACertificateThatIsNotYetValid() {
        CertificateNotYetValidException notYetValid = new CertificateNotYetValidException(NOT_YET_VALID);
        WSSecurityException failure = new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK, notYetValid, "invalidCert");

        assertSame(notYetValid, certificateValidityPeriodFailureFinder.findCertificateValidityPeriodFailure(failure));
    }

    @Test
    void findsNothingInAFailureWithoutCause() {
        WSSecurityException invalidSignature = new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK);

        assertNull(certificateValidityPeriodFailureFinder.findCertificateValidityPeriodFailure(invalidSignature));
    }

    /**
     * A certificate path can fail for other reasons, and a certificate can be wrong in other ways than its validity
     * period: neither is reported as an expired certificate.
     */
    @Test
    void findsNothingInAFailureWithAnotherCause() {
        CertPathValidatorException untrustedIssuer = new CertPathValidatorException("Path does not chain with any of the trust anchors");
        WSSecurityException certificatePathFailure = new WSSecurityException(WSSecurityException.ErrorCode.FAILURE, untrustedIssuer, "certpath", new Object[]{untrustedIssuer.getMessage()});
        WSSecurityException unreadableCertificate = new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK, new CertificateException("Could not parse certificate"), "invalidCert");

        assertNull(certificateValidityPeriodFailureFinder.findCertificateValidityPeriodFailure(certificatePathFailure));
        assertNull(certificateValidityPeriodFailureFinder.findCertificateValidityPeriodFailure(unreadableCertificate));
    }

    @Test
    void describesAnExpiredCertificateWithItsDate() {
        String description = certificateValidityPeriodFailureFinder.describeCertificateValidityPeriodFailure(new CertificateExpiredException(EXPIRED));

        assertEquals("has expired [" + EXPIRED + "]", description);
    }

    @Test
    void describesACertificateThatIsNotYetValidWithItsDate() {
        String description = certificateValidityPeriodFailureFinder.describeCertificateValidityPeriodFailure(new CertificateNotYetValidException(NOT_YET_VALID));

        assertEquals("is not yet valid [" + NOT_YET_VALID + "]", description);
    }
}
