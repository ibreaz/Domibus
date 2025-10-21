package eu.domibus.common.model.configuration;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.AbstractBaseEntity;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;

import javax.persistence.*;
import javax.xml.bind.annotation.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "")
@Entity
@Table(name = "TB_PM_PARTY_CONFIGURATION")
@NamedQueries({

})
public class PartyConfiguration extends AbstractBaseEntity {

    @XmlAttribute(name = "id", required = false)
    @Column(name = "CONFIGURATION_ID")
    protected String configurationId;

    @XmlTransient
    @Column(name = "SECURITY_PROFILE")
    protected String securityProfile;

    @XmlTransient
    @Column(name = "SIGNATURE_CERTIFICATE_ALIAS")
    protected String signatureCertificateAlias;

    @XmlTransient
    @Column(name = "ENCRYPTION_CERTIFICATE_ALIAS")
    protected String encryptionCertificateAlias;

    @Transient
    @XmlElement(name = "securityProfile", required = false)
    protected PartySecurityProfile securityProfileXml;

    public void init(Configuration configuration) {
        final String securityReference = this.securityProfileXml.getSecurityReference();

        final Security security = getSecurity(configuration, securityReference);
        if(security == null) {
            List<ValidationIssue> issues = new ArrayList<>();
            issues.add(new ValidationIssue("Could not find security with name [" + securityReference + "] referenced in party configuration [" + this.configurationId + "]", ValidationIssue.Level.ERROR));
            throw new PModeValidationException(issues);
        }
        securityProfile = security.getSecurityProfile();

        final PartyCertificates partyCertificates = securityProfileXml.getPartyCertificates();
        if (partyCertificates != null) {
            signatureCertificateAlias = partyCertificates.getSignatureCertificateAlias();
            encryptionCertificateAlias = partyCertificates.getEncryptionCertificateAlias();
        }
    }

    private Security getSecurity(Configuration configuration, String securityReference) {
        final Set<Security> securities = configuration.getBusinessProcesses().getSecurities();
        for (Security security : securities) {
            if (security.getName().equals(securityReference)) {
                return security;
            }
        }
        return null;
    }

    public String getConfigurationId() {
        return configurationId;
    }

    public void setConfigurationId(String configurationId) {
        this.configurationId = configurationId;
    }

    public String getSecurityProfile() {
        return securityProfile;
    }

    public void setSecurityProfile(String securityProfile) {
        this.securityProfile = securityProfile;
    }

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
