package eu.domibus.api.pmode.domain;


/**
 * @author Cosmin Baciu
 * @since 3.3
 */
public class LegConfiguration {

    //TODO expose more details from the LegConfiguration entity in this class

    protected ReceptionAwareness receptionAwareness;

    protected Security security;

    public ReceptionAwareness getReceptionAwareness() {
        return receptionAwareness;
    }

    public void setReceptionAwareness(ReceptionAwareness receptionAwareness) {
        this.receptionAwareness = receptionAwareness;
    }

    public Security getSecurity() {
        return security;
    }

    public void setSecurity(Security security) {
        this.security = security;
    }
}
