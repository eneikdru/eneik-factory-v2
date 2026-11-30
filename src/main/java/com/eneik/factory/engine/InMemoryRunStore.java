package com.eneik.factory.engine;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Deterministic in-memory {@link RunStore} used by unit and integration tests.
 *
 * <p>All mutating operations are synchronized and the state change is a true
 * compare-and-set, so the same concurrency guarantees as a SQL
 * {@code UPDATE ... WHERE id = ? AND status = ?} hold for the tests.
 */
public final class InMemoryRunStore implements RunStore {

    private final Map<String, RunRecord> records = new LinkedHashMap<>();

    @Override
    public synchronized void create(RunRecord record) {
        if (records.containsKey(record.getRunId())) {
            throw new IllegalStateException("Run already exists: " + record.getRunId());
        }
        records.put(record.getRunId(), record);
    }

    @Override
    public synchronized Optional<RunRecord> find(String runId) {
        return Optional.ofNullable(records.get(runId));
    }

    @Override
    public synchronized boolean compareAndSetState(String runId, RunState expected, RunState next) {
        RunRecord record = records.get(runId);
        if (record == null || record.getState() != expected) {
            return false;
        }
        record.setState(next);
        return true;
    }

    @Override
    public synchronized void recordStageCompleted(String runId, Stage stage) {
        RunRecord record = records.get(runId);
        if (record == null) {
            throw new IllegalStateException("Unknown run: " + runId);
        }
        record.getCompletedStages().add(stage);
    }

    @Override
    public synchronized void recordHeartbeat(String runId, long atMillis) {
        RunRecord record = records.get(runId);
        if (record == null) {
            throw new IllegalStateException("Unknown run: " + runId);
        }
        record.setLastHeartbeatMillis(atMillis);
    }
}
