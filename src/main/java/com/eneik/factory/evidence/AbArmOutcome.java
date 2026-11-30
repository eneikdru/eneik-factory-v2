package com.eneik.factory.evidence;

import java.util.Objects;

/**
 * Immutable value type describing one arm's outcome inside a Shadow A/B run.
 *
 * <p>Mirrors the {@code evidence_ab_arm_outcome} table. Both arms of a run share
 * the same {@code correlationId} and the run itself carries the identical
 * {@code taskInputRef}, which is what makes the two outcomes comparable.</p>
 */
public record AbArmOutcome(
        String correlationId,
        Arm arm,
        String attemptId,
        DispatchAttempt.Outcome outcome) {

    /** Which side of the Shadow A/B run this outcome belongs to. */
    public enum Arm {
        CONTROL,
        TREATMENT
    }

    public AbArmOutcome {
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(arm, "arm");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(outcome, "outcome");
        if (outcome == DispatchAttempt.Outcome.REQUEUED) {
            throw new IllegalArgumentException("an A/B arm outcome must be terminal, was REQUEUED");
        }
    }
}
