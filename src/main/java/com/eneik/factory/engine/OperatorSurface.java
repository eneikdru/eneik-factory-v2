package com.eneik.factory.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Operator-facing entry point. Every state change is appended to an ordered
 * event log so the operator surface can render the current state without
 * refresh ambiguity: the log is the single source of truth for the view.
 */
public final class OperatorSurface {

    private final OrchestrationEngine engine;
    private final RunStore store;
    private final List<String> eventLog = new ArrayList<>();

    public OperatorSurface(OrchestrationEngine engine, RunStore store) {
        this.engine = engine;
        this.store = store;
    }

    public RunState start(String runId) {
        RunState state = engine.start(runId).getState();
        record(runId, state);
        return state;
    }

    public RunState run(String runId) {
        RunState state = engine.run(runId).getState();
        record(runId, state);
        return state;
    }

    public RunState retry(String runId) {
        RunState state = engine.retry(runId).getState();
        record(runId, state);
        return state;
    }

    public RunState currentState(String runId) {
        return store.find(runId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown run: " + runId))
                .getState();
    }

    public List<String> eventLog() {
        return Collections.unmodifiableList(eventLog);
    }

    private void record(String runId, RunState state) {
        eventLog.add(runId + ":" + state.name());
    }
}
