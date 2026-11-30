package com.eneik.factory.v2.orchestration;

/**
 * Lifecycle state of an orchestration run.
 *
 * <p>{@link #SUCCEEDED} and {@link #FAILED} are absorbing terminal states: once a
 * run reaches one of them no further transition is legal.
 */
public enum RunState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED;

    /**
     * @return {@code true} when this state is terminal and absorbing
     */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED;
    }
}
