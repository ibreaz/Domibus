package eu.domibus.core.ratelimit.hazelcast;

import com.hazelcast.map.EntryProcessor;
import eu.domibus.api.ratelimit.RateLimitConfiguration;
import eu.domibus.core.ratelimit.AcquireRateLimitLeaseCommand;
import eu.domibus.core.ratelimit.RateLimitLeaseResult;
import eu.domibus.core.ratelimit.RateLimiterClusterState;

import java.io.Serializable;
import java.util.Map;

/**
 * Hazelcast command object used to atomically reserve a local lease.
 * */
public class AcquireRateLimitLeaseEntryProcessor implements EntryProcessor<String, RateLimiterClusterState, RateLimitLeaseResult>, Serializable {

    private static final long serialVersionUID = 1L;

    protected final RateLimitConfiguration configuration;
    protected final long requestedUnits;
    protected final long minimumUnits;
    protected final long nowMillis;

    public AcquireRateLimitLeaseEntryProcessor(RateLimitConfiguration configuration, long requestedUnits, long minimumUnits, long nowMillis) {
        this.configuration = configuration;
        this.requestedUnits = requestedUnits;
        this.minimumUnits = minimumUnits;
        this.nowMillis = nowMillis;
    }

    @Override
    public RateLimitLeaseResult process(Map.Entry<String, RateLimiterClusterState> entry) {
        final AcquireRateLimitLeaseCommand.LeaseUpdate update = new AcquireRateLimitLeaseCommand(configuration, requestedUnits, minimumUnits, nowMillis).execute(entry.getValue());
        entry.setValue(update.getState());
        return update.getResult();
    }
}
