package com.eneik.factory.orchestration;

/**
 * Lifecycle states of an orchestration run.
 *
 * <p>Terminal states ({@link #COMPLETED}, {@link #FAILED}) are absorbing: no
 * transition may leave them. This is the single source of truth for the
 * transition table; no other class may encode a second copy of it.
 */
public enum RunState {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
