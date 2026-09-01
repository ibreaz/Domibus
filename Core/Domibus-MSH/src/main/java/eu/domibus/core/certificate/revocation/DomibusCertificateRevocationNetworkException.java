package eu.domibus.core.certificate.revocation;

/**
 * An exception indicating that a networking error occurred while retrieving one or more CRLs from PKIs
 *
 * @author Sebastian-Ion TINCU
 * @since 5.2.2
 */
public class DomibusCertificateRevocationNetworkException extends RuntimeException {

    public DomibusCertificateRevocationNetworkException(String message) {
        super(message);
    }

    public DomibusCertificateRevocationNetworkException(String message, Throwable cause) {
        super(message, cause);
    }

    public DomibusCertificateRevocationNetworkException(Throwable cause) {
        super(cause);
    }
}
