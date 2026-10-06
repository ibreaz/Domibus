package eu.domibus.api.ratelimit;

/** Caller cancellation is never eligible for admission through the storage failure policy. */
public class DomibusRateLimitCancellationException extends DomibusRateLimitException {
    public DomibusRateLimitCancellationException(String message, Throwable cause) {
        super(message, cause);
    }
}
