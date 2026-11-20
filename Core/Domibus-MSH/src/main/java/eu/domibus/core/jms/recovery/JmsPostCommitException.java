package eu.domibus.core.jms.recovery;

import eu.domibus.api.jms.DomibusJMSException;

/**
 * A local JMS commit failed after the owning database transaction was confirmed committed.
 * The committed business outcome must be preserved even if notification recovery could not be persisted.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class JmsPostCommitException extends DomibusJMSException {

    private final boolean recoveryPersisted;

    public JmsPostCommitException(Throwable cause) {
        this(cause, false);
    }

    public JmsPostCommitException(Throwable cause, boolean recoveryPersisted) {
        super(cause);
        this.recoveryPersisted = recoveryPersisted;
    }

    public boolean isRecoveryPersisted() {
        return recoveryPersisted;
    }
}
