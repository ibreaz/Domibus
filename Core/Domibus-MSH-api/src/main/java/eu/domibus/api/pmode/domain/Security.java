package eu.domibus.api.pmode.domain;

import java.util.Objects;

/**
 * @author Lucian FURCA
 * @since 5.1
 */
public class Security {
    protected SecurityProfile securityProfile;

    public SecurityProfile getSecurityProfile() {
        return securityProfile;
    }

    public void setSecurityProfile(SecurityProfile securityProfile) {
        this.securityProfile = securityProfile;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Security security = (Security) o;
        return securityProfile == security.securityProfile;
    }

    @Override
    public int hashCode() {
        return Objects.hash(securityProfile);
    }
}
