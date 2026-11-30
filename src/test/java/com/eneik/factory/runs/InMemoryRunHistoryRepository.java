package com.eneik.factory.runs;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory stand-in for {@link RunHistoryRepository} used by unit tests.
 *
 * <p>It mirrors the compare-and-swap semantics of the JDBC implementation:
 * a transition is rejected unless the run is still RUNNING, and a stage may be
 * recorded at most once per run.
 */
class InMemoryRunHistoryRepository extends RunHistoryRepository {

    private final Map<UUID, RunRecord> runs = new LinkedHashMap<>();
    private final Map<UUID, List<StageTransition>> transitions = new LinkedHashMap<>();
    private long nextId = 1L;

    InMemoryRunHistoryRepository() {
        super(new UnusedDataSource());
    }

    @Override
    public void insertRun(UUID runId, Instant now) {
        runs.put(runId, new RunRecord(runId, RunStatus.RUNNING, null, now, null, now, now, 0L));
        transitions.put(runId, new ArrayList<>());
    }

    @Override
    public Optional<RunRecord> findRun(UUID runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    @Override
    public StageTransition recordTransition(
            UUID runId, String stage, StageOutcome outcome, long durationMillis,
            RunStatus expectedStatus, Instant now) {
        RunRecord current = runs.get(runId);
        if (current == null || current.status() != expectedStatus) {
            throw new RunHistoryException("Run " + runId + " is not in expected status " + expectedStatus);
        }
        List<StageTransition> history = transitions.get(runId);
        for (StageTransition existing : history) {
            if (existing.stage().equals(stage)) {
                throw new RunHistoryException("Stage " + stage + " already recorded for run " + runId);
            }
        }
        StageTransition transition = new StageTransition(nextId++, runId, stage, outcome, durationMillis, now);
        history.add(transition);
        runs.put(runId, new RunRecord(runId, current.status(), stage, now,
                current.failureReason(), current.createdAt(), now, current.version() + 1));
        return transition;
    }

    @Override
    public boolean markFailedIfRunning(UUID runId, String reason, Instant now) {
        RunRecord current = runs.get(runId);
        if (current == null || current.status() != RunStatus.RUNNING) {
            return false;
        }
        runs.put(runId, new RunRecord(runId, RunStatus.FAILED, current.currentStage(), current.lastHeartbeat(),
                reason, current.createdAt(), now, current.version() + 1));
        return true;
    }

    @Override
    public boolean markCompletedIfRunning(UUID runId, Instant now) {
        RunRecord current = runs.get(runId);
        if (current == null || current.status() != RunStatus.RUNNING) {
            return false;
        }
        runs.put(runId, new RunRecord(runId, RunStatus.COMPLETED, current.currentStage(), current.lastHeartbeat(),
                current.failureReason(), current.createdAt(), now, current.version() + 1));
        return true;
    }

    @Override
    public Optional<String> lastSuccessfulStage(UUID runId) {
        List<StageTransition> history = transitions.getOrDefault(runId, List.of());
        String last = null;
        for (StageTransition transition : history) {
            if (transition.outcome() == StageOutcome.SUCCEEDED) {
                last = transition.stage();
            }
        }
        return Optional.ofNullable(last);
    }

    @Override
    public List<StageTransition> transitions(UUID runId) {
        return List.copyOf(transitions.getOrDefault(runId, List.of()));
    }

    @Override
    public List<UUID> findStalledRuns(Instant threshold) {
        List<UUID> stalled = new ArrayList<>();
        for (RunRecord record : runs.values()) {
            if (record.status() == RunStatus.RUNNING && record.lastHeartbeat().isBefore(threshold)) {
                stalled.add(record.id());
            }
        }
        return stalled;
    }
}
