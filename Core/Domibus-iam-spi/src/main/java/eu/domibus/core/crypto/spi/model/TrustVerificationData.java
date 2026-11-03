package eu.domibus.core.crypto.spi.model;

import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.regex.Pattern;

/**
 * Data required for trust verification of incoming certificates.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
public class TrustVerificationData {

    protected X509Certificate[] certs;
    protected boolean enableRevocation;
    protected Collection<Pattern> subjectCertConstraints;
    protected Collection<Pattern> issuerCertConstraints;

    public TrustVerificationData() {
    }

    public TrustVerificationData(X509Certificate[] certs, boolean enableRevocation,
                                 Collection<Pattern> subjectCertConstraints, Collection<Pattern> issuerCertConstraints) {
        this.certs = certs;
        this.enableRevocation = enableRevocation;
        this.subjectCertConstraints = subjectCertConstraints;
        this.issuerCertConstraints = issuerCertConstraints;
    }

    public X509Certificate[] getCerts() {
        return certs;
    }

    public void setCerts(X509Certificate[] certs) {
        this.certs = certs;
    }

    public boolean isEnableRevocation() {
        return enableRevocation;
    }

    public void setEnableRevocation(boolean enableRevocation) {
        this.enableRevocation = enableRevocation;
    }

    public Collection<Pattern> getSubjectCertConstraints() {
        return subjectCertConstraints;
    }

    public void setSubjectCertConstraints(Collection<Pattern> subjectCertConstraints) {
        this.subjectCertConstraints = subjectCertConstraints;
    }

    public Collection<Pattern> getIssuerCertConstraints() {
        return issuerCertConstraints;
    }

    public void setIssuerCertConstraints(Collection<Pattern> issuerCertConstraints) {
        this.issuerCertConstraints = issuerCertConstraints;
    }
}
