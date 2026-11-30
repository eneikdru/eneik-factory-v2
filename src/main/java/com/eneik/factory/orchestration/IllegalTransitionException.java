package com.eneik.factory.orchestration;

/**
 * Typed error raised when a transition is not declared by the state machine.
 * Thrown before any persistence call, so a rejected transition persists nothing.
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
