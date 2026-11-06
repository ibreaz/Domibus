package eu.domibus.api.jms.listener;

/** The observed state of one listener container on the local server. */
public final class JmsListenerStatus {

    private final String name;
    private final String domain;
    private final Boolean running;
    private final boolean administrativelyExcluded;
    private final String operation;
    private final String error;

    public JmsListenerStatus(String name, String domain, Boolean running, boolean administrativelyExcluded,
                             String operation, String error) {
        this.name = name;
        this.domain = domain;
        this.running = running;
        this.administrativelyExcluded = administrativelyExcluded;
        this.operation = operation;
        this.error = error;
    }

    public String getName() {
        return name;
    }

    /** The domain code, when known. */
    public String getDomain() {
        return domain;
    }

    /** Last observed running flag; null until available. A stopped container may still have work in flight. */
    public Boolean getRunning() {
        return running;
    }

    public boolean isAdministrativelyExcluded() {
        return administrativelyExcluded;
    }

    /** STOPPING or STARTING while an operation is in progress; otherwise null. */
    public String getOperation() {
        return operation;
    }

    public String getError() {
        return error;
    }
}
