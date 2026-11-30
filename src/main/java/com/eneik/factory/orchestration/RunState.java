package com.eneik.factory.orchestration;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * States of a single orchestration run and the transitions the state machine permits.
 *
 * <p>{@link #SUCCEEDED} and {@link #FAILED} are terminal: no transition leaves them.
 */
public enum RunState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED;

    /**
     * Returns whether a transition from this state to {@code target} is permitted.
     *
     * @param target the requested target state
     * @return {@code true} only for a declared transition
     */
    public boolean canTransitionTo(RunState target) {
        return allowedTargets().contains(target);
    }

    private Set<RunState> allowedTargets() {
        switch (this) {
            case PENDING:
                return EnumSet.of(RUNNING, FAILED);
            case RUNNING:
                return EnumSet.of(SUCCEEDED, FAILED);
            case SUCCEEDED:
            case FAILED:
            default:
                return Collections.emptySet();
        }
    }
}
