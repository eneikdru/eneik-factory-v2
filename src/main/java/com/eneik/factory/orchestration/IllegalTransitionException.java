package com.eneik.factory.orchestration;

/**
 * Typed error raised when a run-state transition is not permitted.
 *
 * <p>Carries both the current and the requested state so the caller can diagnose the rejection
 * without re-reading the row it just tried to change.
 */
public final class IllegalTransitionException extends RuntimeException {

    private final String runId;
    private final RunState from;
    private final RunState to;

    public IllegalTransitionException(String runId, RunState from, RunState to) {
        super("illegal transition for run " + runId + ": " + from + " -> " + to);
        this.runId = runId;
        this.from = from;
        this.to = to;
    }

    public String runId() {
        return runId;
    }

    public RunState from() {
        return from;
    }

    public RunState to() {
        return to;
    }
}
