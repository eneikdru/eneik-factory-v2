package com.eneik.factory.engine;

/** Raised when a caller requests a transition the state machine forbids. */
public class IllegalTransitionException extends RuntimeException {

    private final RunState from;
    private final RunState to;

    public IllegalTransitionException(RunState from, RunState to) {
        super("Illegal transition: " + from + " -> " + to);
        this.from = from;
        this.to = to;
    }

    public RunState getFrom() {
        return from;
    }

    public RunState getTo() {
        return to;
    }
}
