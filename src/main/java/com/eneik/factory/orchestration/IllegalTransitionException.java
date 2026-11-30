package com.eneik.factory.orchestration;

/**
 * Typed error raised when a state transition is not permitted by the run state machine.
 *
 * <p>Thrown before any persistence occurs, so a rejected transition never leaves
 * partial state behind.
 */
public class IllegalTransitionException extends RuntimeException {

    private final RunState from;
    private final RunState to;

    public IllegalTransitionException(RunState from, RunState to) {
        super("Illegal transition: " + from + " -> " + to);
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
