package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Guards run-state transitions.
 *
 * <p>The guard is evaluated in the same call that would persist the new state, so an illegal
 * request is rejected before any write happens. Callers must not read the state, decide
 * separately, and then write: that read-then-save window is exactly the defect this class
 * exists to close.
 */
public final class RunStateMachine {

    /**
     * Validates the transition and returns the target state, or throws.
     *
     * @throws IllegalTransitionException if the transition is not permitted
     */
    public RunState transition(String runId, RunState from, RunState to) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!from.canTransitionTo(to)) {
            throw new IllegalTransitionException(runId, from, to);
        }
        return to;
    }
}
