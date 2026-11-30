package com.eneik.factory.engine;

import java.util.Objects;

/**
 * Minimal orchestration engine: drives a run through {@link Stage}s, applies
 * retries with a bounded budget, resumes from the last completed stage after a
 * crash, and fails a run whose heartbeat has gone stale.
 *
 * <p>All lifecycle writes go through {@link RunStore#compareAndSetState}, never
 * a read-then-save, so a concurrent writer cannot resurrect a terminal run.
 */
public final class OrchestrationEngine {

    private final RunStore store;
    private final StageExecutor executor;
    private final Clock clock;
    private final int maxAttempts;
    private final long heartbeatTimeoutMillis;

    public OrchestrationEngine(RunStore store,
                               StageExecutor executor,
                               Clock clock,
                               int maxAttempts,
                               long heartbeatTimeoutMillis) {
        this.store = Objects.requireNonNull(store, "store");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.maxAttempts = maxAttempts;
        this.heartbeatTimeoutMillis = heartbeatTimeoutMillis;
    }

    public RunRecord start(String runId) {
        RunRecord record = new RunRecord(runId, RunState.PENDING, clock.nowMillis());
        store.create(record);
        transition(runId, RunState.PENDING, RunState.RUNNING);
        return store.find(runId).orElseThrow();
    }

    /**
     * Executes (or resumes) the run. Stages already recorded as completed are
     * skipped, so a resumed run produces no duplicated side effects.
     */
    public RunRecord run(String runId) {
        RunRecord record = require(runId);
        if (record.getState().isTerminal()) {
            return record;
        }
        if (record.getState() == RunState.PENDING) {
            transition(runId, RunState.PENDING, RunState.RUNNING);
        }

        while (true) {
            record = require(runId);
            Stage stage = record.nextStage();
            if (stage == null) {
                transition(runId, record.getState(), RunState.COMPLETED);
                return require(runId);
            }
            if (!executeWithRetries(runId, stage)) {
                return require(runId);
            }
        }
    }

    private boolean executeWithRetries(String runId, Stage stage) {
        int attempt = 0;
        while (attempt < maxAttempts) {
            attempt++;
            RunRecord record = require(runId);
            if (record.getState() == RunState.RETRYING) {
                transition(runId, RunState.RETRYING, RunState.RUNNING);
            }
            store.recordHeartbeat(runId, clock.nowMillis());
            try {
                executor.execute(runId, stage);
                store.recordStageCompleted(runId, stage);
                return true;
            } catch (RuntimeException failure) {
                RunRecord current = require(runId);
                current.setAttempts(attempt);
                if (attempt >= maxAttempts) {
                    transition(runId, current.getState(), RunState.FAILED);
                    return false;
                }
                transition(runId, current.getState(), RunState.RETRYING);
            }
        }
        return false;
    }

    /** Marks a run failed when its last heartbeat is older than the timeout. */
    public boolean checkHeartbeat(String runId) {
        RunRecord record = require(runId);
        if (record.getState().isTerminal()) {
            return false;
        }
        long age = clock.nowMillis() - record.getLastHeartbeatMillis();
        if (age > heartbeatTimeoutMillis) {
            return store.compareAndSetState(runId, record.getState(), RunState.FAILED);
        }
        return false;
    }

    public RunRecord retry(String runId) {
        RunRecord record = require(runId);
        if (record.getState() != RunState.FAILED) {
            throw new IllegalTransitionException(record.getState(), RunState.RUNNING);
        }
        if (!store.compareAndSetState(runId, RunState.FAILED, RunState.RUNNING)) {
            throw new IllegalStateException("Concurrent modification of run " + runId);
        }
        return require(runId);
    }

    private void transition(String runId, RunState from, RunState to) {
        if (!TransitionTable.isLegal(from, to)) {
            throw new IllegalTransitionException(from, to);
        }
        if (!store.compareAndSetState(runId, from, to)) {
            throw new IllegalStateException(
                    "Concurrent modification of run " + runId + " (expected " + from + ")");
        }
    }

    private RunRecord require(String runId) {
        return store.find(runId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown run: " + runId));
    }
}
