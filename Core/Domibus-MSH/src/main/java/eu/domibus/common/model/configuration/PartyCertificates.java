
package eu.domibus.common.model.configuration;

import javax.xml.bind.annotation.*;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "", propOrder = "")
@XmlRootElement(name = "certificates", namespace = "http://domibus.eu/configuration")
public class PartyCertificates {

    @XmlAttribute(name = "signature", required = true)
    protected String signatureCertificateAlias;

    @XmlAttribute(name = "encryption", required = true)
    protected String encryptionCertificateAlias;

    public String getSignatureCertificateAlias() {
        return signatureCertificateAlias;
    }

    public void setSignatureCertificateAlias(String signatureCertificateAlias) {
        this.signatureCertificateAlias = signatureCertificateAlias;
    }

    public String getEncryptionCertificateAlias() {
        return encryptionCertificateAlias;
    }

    public void setEncryptionCertificateAlias(String encryptionCertificateAlias) {
        this.encryptionCertificateAlias = encryptionCertificateAlias;
    }
}
