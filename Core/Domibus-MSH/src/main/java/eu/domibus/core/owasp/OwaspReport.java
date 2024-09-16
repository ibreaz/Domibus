package eu.domibus.core.owasp;

import java.util.List;

public class OwaspReport {
    private List<OwaspVulnerability> vulnerabilities;

    // Getters and Setters

    public List<OwaspVulnerability> getVulnerabilities() {
        return vulnerabilities;
    }

    public void setVulnerabilities(List<OwaspVulnerability> vulnerabilities) {
        this.vulnerabilities = vulnerabilities;
    }
}

