package com.eneik.factory.engine;

import java.util.Optional;

/**
 * Persistence port for runs.
 *
 * <p>{@link #compareAndSetState(String, RunState, RunState)} is the only way to
 * change a run's lifecycle state. It must be atomic: it succeeds only when the
 * stored state still equals {@code expected}. This closes the read-then-save
 * window in which a concurrent writer could resurrect a terminal run.
 */
public interface RunStore {

    void create(RunRecord record);

    Optional<RunRecord> find(String runId);

    boolean compareAndSetState(String runId, RunState expected, RunState next);

    void recordStageCompleted(String runId, Stage stage);

    void recordHeartbeat(String runId, long atMillis);
}
