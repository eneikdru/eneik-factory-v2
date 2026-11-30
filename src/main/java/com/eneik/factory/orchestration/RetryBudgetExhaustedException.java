package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Typed failure raised when a stage exhausts its retry budget.
 *
 * <p>The message names the stage and the attempt count so that a failed run is
 * diagnosable without inspecting the persistence layer. This is the single
 * carrier of that information for the orchestration slice; no second formula
 * or second message format is introduced elsewhere.</p>
 */
public final class RetryBudgetExhaustedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String stageName;
    private final int attemptCount;

    public RetryBudgetExhaustedException(String stageName, int attemptCount) {
        super("Stage '" + Objects.requireNonNull(stageName, "stageName") + "' exhausted its retry budget after "
                + attemptCount + " attempt(s)");
        if (attemptCount < 0) {
            throw new IllegalArgumentException("attemptCount must not be negative: " + attemptCount);
        }
        this.stageName = stageName;
        this.attemptCount = attemptCount;
    }

    public String stageName() {
        return stageName;
    }

    public int attemptCount() {
        return attemptCount;
    }
}
