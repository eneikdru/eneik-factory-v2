package com.eneik.factory.orchestration;

/**
 * Typed error raised when a caller requests a state transition that the
 * orchestration state machine does not permit.
 *
 * <p>Thrown <em>before</em> any state is persisted, so a rejected transition
 * leaves the run and stage untouched.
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

    public String getEntity() {
        return entity;
    }

    public String getFrom() {
        return from;
    }

    public String getTo() {
        return to;
    }
}
