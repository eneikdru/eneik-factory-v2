package com.eneik.factory.orchestration;

/**
 * Bounded retry budget for a single stage.
 *
 * <p>The budget is expressed as a maximum number of attempts (not "retries"), because
 * "retries" is ambiguous by one and ambiguity here is a real off-by-one defect class.
 */
public final class RetryPolicy {

    private final int maxAttempts;

    public RetryPolicy(int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1, was " + maxAttempts);
        }
        this.maxAttempts = maxAttempts;
    }

    public static RetryPolicy ofAttempts(int maxAttempts) {
        return new RetryPolicy(maxAttempts);
    }

    public int maxAttempts() {
        return maxAttempts;
    }

    /**
     * Single predicate used both by the loop and by the exhaustion check, so the two can
     * never disagree about when the budget is spent.
     */
    public boolean hasBudgetFor(int nextAttemptNumber) {
        return nextAttemptNumber <= maxAttempts;
    }
}
