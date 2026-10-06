package eu.domibus.api.ratelimit;

/** Waiting ended without a completed acquisition; the shared operation remains tracked. */
public class DomibusRateLimitAcquisitionTimeoutException extends DomibusRateLimitStorageException {
    public DomibusRateLimitAcquisitionTimeoutException(String storageKey) {
        super("Rate limiter acquisition wait timed out for [" + storageKey + "]", null);
    }
}
