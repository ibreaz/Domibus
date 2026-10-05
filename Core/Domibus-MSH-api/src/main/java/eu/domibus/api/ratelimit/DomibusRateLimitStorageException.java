package eu.domibus.api.ratelimit;

/**
 * A recognized storage-availability failure preventing verified quota acquisition.
 * Storage adapters must preserve the backend cause and use this exception only for known
 * availability conditions. Validation, configuration, programming, cancellation and
 * interruption failures must not be translated into this exception.
 *
 * <p>The configured failure policy may permit an unverified admission for the affected rule;
 * this exception does not establish quota exhaustion or provide a successful lease.</p>
 */
public class DomibusRateLimitStorageException extends DomibusRateLimitException {

    public DomibusRateLimitStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
