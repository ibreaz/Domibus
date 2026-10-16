package eu.domibus.core.jms.recovery;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Persisted recovery content; unknown fields allow compatible additions.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class JmsRecoveryBatchContent {

    private List<JmsMessageSnapshot> snapshots;

    public List<JmsMessageSnapshot> getSnapshots() {
        return snapshots;
    }

    public void setSnapshots(List<JmsMessageSnapshot> snapshots) {
        this.snapshots = snapshots;
    }
}
