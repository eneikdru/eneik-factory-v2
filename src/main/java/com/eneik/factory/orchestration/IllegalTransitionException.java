package com.eneik.factory.orchestration;

/**
 * Typed rejection of a state transition that the run state machine does not permit.
 *
 * <p>Thrown before any state is persisted, so a rejected request leaves the run untouched.
 */
public class IllegalTransitionException extends RuntimeException {

    private final RunState from;
    private final RunState to;

    public IllegalTransitionException(RunState from, RunState to) {
        super("illegal transition " + from + " -> " + to);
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
