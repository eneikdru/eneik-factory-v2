package com.eneik.factory.orchestration;

/**
 * Bounded retry policy for a stage.
 *
 * <p>{@code maxAttempts} is the total number of attempts allowed, including
 * the first one. A policy of {@code maxAttempts = 3} permits attempt 1, 2 and
 * 3; a fourth attempt is refused. The policy is immutable and pure so tests
 * are reproducible without a clock or RNG.
 */
public final class RetryPolicy {

    private final int maxAttempts;

    public RetryPolicy(int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1, got " + maxAttempts);
        }
        this.maxAttempts = maxAttempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    /**
     * @param attemptsAlreadyMade number of attempts already recorded (>= 0)
     * @return true if another attempt may be started
     */
    public boolean allowsAnotherAttempt(int attemptsAlreadyMade) {
        if (attemptsAlreadyMade < 0) {
            throw new IllegalArgumentException("attemptsAlreadyMade must be >= 0");
        }
        return attemptsAlreadyMade < maxAttempts;
    }
}
