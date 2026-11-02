package eu.domibus.core.jms.recovery;

import eu.domibus.api.model.AbstractBaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Lob;
import jakarta.persistence.NamedQueries;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;

import java.util.Date;

/**
 * Stored in the current domain schema; snapshots allow replay independently of message retention.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Entity
@Table(name = "TB_JMS_RECOVERY")
@NamedQueries({
        @NamedQuery(name = "JmsRecoveryBatch.findDue", query = "select b.entityId from JmsRecoveryBatch b where b.exhausted = false "
                + "and b.creationTime > :expiryCutoff "
                + "and b.nextAttempt <= :now order by b.nextAttempt, b.creationTime, b.entityId"),
        // nextAttempt is initialized at batch creation and advanced only when a failed attempt is rescheduled.
        // It stays unchanged here so an interrupted attempt remains eligible for retry.
        @NamedQuery(name = "JmsRecoveryBatch.recordAttempt", query = "update JmsRecoveryBatch b set b.attempts = b.attempts + 1 "
                + "where b.entityId = :id and b.exhausted = false "
                + "and b.creationTime > :expiryCutoff and b.nextAttempt <= :now"),
        @NamedQuery(name = "JmsRecoveryBatch.delete", query = "delete from JmsRecoveryBatch b where b.entityId = :id"),
        @NamedQuery(name = "JmsRecoveryBatch.updateRetry", query = "update JmsRecoveryBatch b set b.nextAttempt = :next, b.lastError = :error "
                + "where b.entityId = :id and b.exhausted = false"),
        @NamedQuery(name = "JmsRecoveryBatch.findOverdue", query = "select b from JmsRecoveryBatch b where b.exhausted = false "
                + "and b.creationTime > :expiryCutoff "
                + "and b.creationTime <= :cutoff and (b.lastAlert is null or b.lastAlert <= :cutoff) order by b.creationTime, b.entityId"),
        @NamedQuery(name = "JmsRecoveryBatch.updateLastAlert", query = "update JmsRecoveryBatch b set b.lastAlert = :now "
                + "where b.entityId = :id and b.exhausted = false "
                + "and b.creationTime > :expiryCutoff and (b.lastAlert is null or b.lastAlert <= :cutoff)"),
        @NamedQuery(name = "JmsRecoveryBatch.findExpired", query = "select b.entityId from JmsRecoveryBatch b where b.exhausted = false "
                + "and b.creationTime <= :expiryCutoff order by b.creationTime, b.entityId"),
        @NamedQuery(name = "JmsRecoveryBatch.markExhausted", query = "update JmsRecoveryBatch b set b.exhausted = true, b.exhaustedAt = :now "
                + "where b.entityId = :id and b.exhausted = false and b.creationTime <= :expiryCutoff"),
        @NamedQuery(name = "JmsRecoveryBatch.findExhaustedForCleanup", query = "select b.entityId from JmsRecoveryBatch b "
                + "where b.exhausted = true and b.exhaustedAt <= :cutoff order by b.exhaustedAt, b.entityId"),
        @NamedQuery(name = "JmsRecoveryBatch.deleteExhausted", query = "delete from JmsRecoveryBatch b where b.entityId in :ids "
                + "and b.exhausted = true and b.exhaustedAt <= :cutoff")
})
public class JmsRecoveryBatch extends AbstractBaseEntity {
    @Column(name = "MESSAGE_ID", nullable = false)
    private String messageId;

    @Lob
    @Column(name = "JMS_SNAPSHOTS", nullable = false)
    private String snapshots;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "NEXT_ATTEMPT", nullable = false)
    private Date nextAttempt;

    @Column(name = "ATTEMPTS", nullable = false)
    private long attempts;

    /** Stops automatic retries and overdue alerts after expiry; snapshots are retained until exhausted-batch cleanup. */
    @Column(name = "EXHAUSTED", nullable = false)
    private boolean exhausted;

    /** Time when automatic retries stopped; starts the retention period for exhausted-batch cleanup. */
    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "EXHAUSTED_AT")
    private Date exhaustedAt;

    /** Exception class name from the latest failed recovery attempt; excludes the exception message and stack trace. */
    @Column(name = "LAST_ERROR", length = 2000)
    private String lastError;

    /**
     * Time last selected for overdue logging; persists across restarts to limit repeated logs
     * using domibus.jms.recovery.alert.seconds.
     */
    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "LAST_ALERT")
    private Date lastAlert;

    public JmsRecoveryBatch() {
        // JPA
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getSnapshots() {
        return snapshots;
    }

    public void setSnapshots(String snapshots) {
        this.snapshots = snapshots;
    }

    public Date getNextAttempt() {
        return nextAttempt;
    }

    public void setNextAttempt(Date nextAttempt) {
        this.nextAttempt = nextAttempt;
    }

    public long getAttempts() {
        return attempts;
    }

    public void setAttempts(long attempts) {
        this.attempts = attempts;
    }

    public boolean isExhausted() {
        return exhausted;
    }

    public void setExhausted(boolean exhausted) {
        this.exhausted = exhausted;
    }

    public Date getExhaustedAt() {
        return exhaustedAt;
    }

    public void setExhaustedAt(Date exhaustedAt) {
        this.exhaustedAt = exhaustedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public Date getLastAlert() {
        return lastAlert;
    }

    public void setLastAlert(Date lastAlert) {
        this.lastAlert = lastAlert;
    }
}
