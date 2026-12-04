package eu.domibus.core.certificate;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.springframework.stereotype.Service;

import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.util.List;

/**
 * Tells whether a failure that WSS4J reported while it processed the security header of a message means that a
 * certificate is outside its validity period: it has expired, or it is not yet valid.
 * <p>
 * The certificate a message is signed with is validated on what WSS4J verified, so WSS4J is the first to meet such a
 * certificate. It reports it in two ways: as a failed check, like an invalid signature, when the certificate itself is
 * trusted, and as a general failure when the certificate is trusted through its issuer. In both, what Java reported
 * about the validity period is kept among the causes of the failure, and that is what is looked for here.
 * <p>
 * Both sides of an exchange use it to name the cause: the receiving side in the error it answers the sender with, and
 * the sending side in the error it records when the response is rejected. Only the verdict of WSS4J is read; no
 * certificate is read from the message.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Service
public class CertificateValidityPeriodFailureFinder {

    /**
     * Looks among the causes of a failure reported by WSS4J for the one that says a certificate has expired or is not
     * yet valid. It is the direct cause when the certificate itself is trusted, and the cause of the failed
     * certificate path when the certificate is trusted through its issuer.
     *
     * @param wsSecurityException the failure reported by WSS4J
     * @return the cause that reports the validity period, or {@code null} when the failure has another reason
     */
    public CertificateException findCertificateValidityPeriodFailure(WSSecurityException wsSecurityException) {
        final List<Throwable> failureAndItsCauses = ExceptionUtils.getThrowableList(wsSecurityException);
        for (Throwable throwable : failureAndItsCauses) {
            if (throwable instanceof CertificateExpiredException || throwable instanceof CertificateNotYetValidException) {
                return (CertificateException) throwable;
            }
        }
        return null;
    }

    /**
     * Says in words what is wrong with the validity period, with the date Java reports for it. The result completes a
     * sentence whose subject is the certificate: {@code has expired [NotAfter: ...]} or
     * {@code is not yet valid [NotBefore: ...]}.
     *
     * @param validityPeriodFailure the cause found by {@link #findCertificateValidityPeriodFailure(WSSecurityException)}
     * @return the words that say whether the certificate has expired or is not yet valid, and the date
     */
    public String describeCertificateValidityPeriodFailure(CertificateException validityPeriodFailure) {
        String validityPeriodProblem = "is not yet valid";
        if (validityPeriodFailure instanceof CertificateExpiredException) {
            validityPeriodProblem = "has expired";
        }
        return validityPeriodProblem + " [" + validityPeriodFailure.getMessage() + "]";
    }
}
