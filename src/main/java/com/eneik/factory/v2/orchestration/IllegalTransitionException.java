package com.eneik.factory.v2.orchestration;

/**
 * Typed error raised when an illegal run-state transition is requested.
 *
 * <p>Thrown before any state is mutated, so a rejected transition never persists
 * a partial change.
 */
public class IllegalTransitionException extends RuntimeException {

    private final RunState from;
    private final RunState to;

    public IllegalTransitionException(RunState from, RunState to) {
        super("illegal transition: " + from + " -> " + to);
        this.from = from;
        this.to = to;
    }

    public RunState from() {
        return from;
    }

    public RunState to() {
        return to;
    }
}
