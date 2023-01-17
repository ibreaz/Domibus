package eu.domibus.core.crypto.spi.model;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
public class UserMessagePmodeData {

    private final String serviceName;

    private final String actionName;

    private final String partyName;

    private final String securityProfileName;


    public UserMessagePmodeData(String serviceName, String actionName, String partyName, String securityProfileName) {
        this.serviceName = serviceName;
        this.actionName = actionName;
        this.partyName = partyName;
        this.securityProfileName = securityProfileName;
    }

    public String getServiceName() {
        return serviceName;
    }

    public String getActionName() {
        return actionName;
    }

    public String getPartyName() {
        return partyName;
    }

    public String getSecurityProfileName() {
        return securityProfileName;
    }
}
