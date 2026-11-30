package com.eneik.factory.orchestration;

/**
 * Typed error raised when a state transition is not permitted by the state machine.
 *
 * <p>Thrown before any state is persisted, so a rejected transition leaves no trace.
 */
public class IllegalTransitionException extends RuntimeException {

    private final String entity;
    private final String from;
    private final String to;

    public IllegalTransitionException(String entity, String from, String to) {
        super("Illegal transition for " + entity + ": " + from + " -> " + to);
        this.entity = entity;
        this.from = from;
        this.to = to;
    }

    public String entity() {
        return entity;
    }

    public String from() {
        return from;
    }

    public String to() {
        return to;
    }
}
