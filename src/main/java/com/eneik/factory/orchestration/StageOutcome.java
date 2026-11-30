package com.eneik.factory.orchestration;

import java.util.List;

/**
 * Result of executing one stage under the retry policy.
 *
 * @param stageName the rigid name of the stage that was executed
 * @param attempts  every attempt made, in order, including the successful one
 * @param succeeded whether the stage eventually succeeded within its retry budget
 */
public record StageOutcome(String stageName, List<Attempt> attempts, boolean succeeded) {

    public StageOutcome {
        attempts = List.copyOf(attempts);
    }

    /** Number of attempts made for this stage. */
    public int attemptCount() {
        return attempts.size();
    }

    /**
     * A single attempt at executing a stage.
     *
     * @param number  one-based attempt number
     * @param success whether this attempt succeeded
     * @param error   failure detail, {@code null} when the attempt succeeded
     */
    public record Attempt(int number, boolean success, String error) {
    }
}
