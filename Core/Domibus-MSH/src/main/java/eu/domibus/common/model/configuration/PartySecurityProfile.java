package eu.domibus.common.model.configuration;

import javax.xml.bind.annotation.*;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "")
public class PartySecurityProfile {

    @XmlAttribute(name = "securityRef", required = true)
    protected String securityReference;

    @XmlElement(name = "certificates", required = true)
    protected PartyCertificates partyCertificates;

    public String getSecurityReference() {
        return securityReference;
    }

    public void setSecurityReference(String securityReference) {
        this.securityReference = securityReference;
    }

    public PartyCertificates getPartyCertificates() {
        return partyCertificates;
    }

    public void setPartyCertificates(PartyCertificates partyCertificates) {
        this.partyCertificates = partyCertificates;
    }
}
