package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.security.CertificatePurpose;

import java.security.cert.X509Certificate;

/**
 * Describes one certificate required by the sending profile for which a static party's truststore entry
 * is missing or differs from the certificate discovered in SMP. The validator reports it when comparing
 * a FINAL_RECIPIENT result with a static receiver; the certificate store service uses it to decide whether
 * the shared local access point's entry can be replaced after a certificate renewal.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class StaticCertificateMismatch {

    private final CertificatePurpose purpose;

    private final String alias;

    private final X509Certificate truststoreCertificate;

    private final X509Certificate discoveredCertificate;

    /**
     * @param purpose               certificate purpose required by the sending profile
     * @param alias                 truststore alias of the static party for that purpose
     * @param truststoreCertificate certificate currently stored at the alias; null when the alias is absent
     * @param discoveredCertificate certificate published in SMP for that purpose; null when SMP has none
     */
    public StaticCertificateMismatch(CertificatePurpose purpose, String alias,
                                     X509Certificate truststoreCertificate, X509Certificate discoveredCertificate) {
        this.purpose = purpose;
        this.alias = alias;
        this.truststoreCertificate = truststoreCertificate;
        this.discoveredCertificate = discoveredCertificate;
    }

    public CertificatePurpose getPurpose() {
        return purpose;
    }

    public String getAlias() {
        return alias;
    }

    public X509Certificate getTruststoreCertificate() {
        return truststoreCertificate;
    }

    public X509Certificate getDiscoveredCertificate() {
        return discoveredCertificate;
    }

}
