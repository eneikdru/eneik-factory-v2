package com.eneik.factory.orchestration;

/**
 * Bounded retry budget for a stage (ADR-003 section 3).
 *
 * <p>The policy is injected so that retry behaviour is reproducible and never depends on a
 * clock or a random source.
 */
public final class RetryPolicy {

    private final int maxAttempts;

    public RetryPolicy(int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.maxAttempts = maxAttempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    /**
     * Returns whether another attempt is allowed after {@code attemptsMade} attempts.
     */
    public boolean allowsAnotherAttempt(int attemptsMade) {
        return attemptsMade < maxAttempts;
    }
}
