package com.eneik.factory.orchestration;

/**
 * Lifecycle states of an orchestration run (ADR-003 section 1).
 */
public enum RunState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED;
    }

    /**
     * Returns whether the transition {@code this -> target} is legal.
     */
    public boolean canTransitionTo(RunState target) {
        if (target == null) {
            return false;
        }
        switch (this) {
            case PENDING:
                return target == RUNNING;
            case RUNNING:
                return target == RUNNING || target == SUCCEEDED || target == FAILED;
            case SUCCEEDED:
            case FAILED:
            default:
                return false;
        }
    }
}
