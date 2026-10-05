package eu.domibus.api.ratelimit;

/**
 * Admission outcome for one resolved rate limiter rule.
 */
public enum RateLimitOutcome {

    /** The request was covered by quota. */
    ACCEPTED,

    /** Admission permitted by policy after a classified storage failure; quota was not verified. */
    ALLOWED_UNVERIFIED,

    /** The request fits the allowance, but insufficient quota is currently available. */
    QUOTA_EXHAUSTED,

    /** New units are needed and the full request cost exceeds the configured allowance. */
    COST_EXCEEDS_LIMIT
}
