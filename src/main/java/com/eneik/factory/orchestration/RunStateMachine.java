package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * Guards transitions of a run and persists only permitted ones.
 *
 * <p>An illegal transition is rejected with {@link IllegalTransitionException} before the
 * store is touched, so no state is persisted for a rejected request. The store applies the
 * write as a compare-and-set on the expected current state, closing the read-then-save
 * window between the guard and the write.
 */
public final class RunStateMachine {

    private final RunStore store;

    public RunStateMachine(RunStore store) {
        this.store = Objects.requireNonNull(store, "store must not be null");
    }

    /**
     * Transitions the run to {@code target}.
     *
     * @param runId  the run identifier
     * @param target the requested target state
     * @return the persisted state
     * @throws IllegalTransitionException if the transition is not permitted
     * @throws IllegalStateException      if the run does not exist or changed concurrently
     */
    public RunState transition(String runId, RunState target) {
        Objects.requireNonNull(runId, "runId must not be null");
        Objects.requireNonNull(target, "target must not be null");
        RunState current = store.findState(runId)
                .orElseThrow(() -> new IllegalStateException("unknown run " + runId));
        if (!current.canTransitionTo(target)) {
            throw new IllegalTransitionException(current, target);
        }
        if (!store.compareAndSetState(runId, current, target)) {
            throw new IllegalStateException("concurrent state change for run " + runId);
        }
        return target;
    }

    /** Persistence port for run state. */
    public interface RunStore {

        /** Returns the current state of the run, or empty when it does not exist. */
        java.util.Optional<RunState> findState(String runId);

        /**
         * Atomically sets the state only if it currently equals {@code expected}.
         *
         * @return {@code true} when the write was applied
         */
        boolean compareAndSetState(String runId, RunState expected, RunState target);
    }
}
