package com.eneik.factory.orchestration;

/**
 * Typed error raised when a state transition is not permitted by the run state machine.
 *
 * <p>Throwing this exception guarantees that no state has been persisted: the guard runs
 * before any write (see ADR-003 section 1).
 */
public class IllegalTransitionException extends RuntimeException {

    private final RunState from;
    private final RunState to;

    public IllegalTransitionException(RunState from, RunState to) {
        super("Illegal transition from " + from + " to " + to);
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
