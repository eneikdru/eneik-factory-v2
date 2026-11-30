package com.eneik.factory.v2.persistence;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Deterministic in-memory double mirroring RunStore's compare-and-swap semantics. */
class InMemoryRunStore {

    private final Map<String, RunStore.RunSnapshot> runs = new HashMap<>();
    private final Map<String, List<String>> transitions = new HashMap<>();

    void createRun(String runId, Instant now) {
        runs.putIfAbsent(runId, new RunStore.RunSnapshot(runId, "PENDING", null, null, 0L, now));
    }

    Optional<RunStore.RunSnapshot> findRun(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    boolean recordTransition(
            String runId,
            String expectedStatus,
            String stage,
            String outcome,
            Duration duration,
            Instant now) {
        RunStore.RunSnapshot current = runs.get(runId);
        if (current == null || !current.status().equals(expectedStatus)) {
            return false;
        }
        String nextStatus = "SUCCEEDED".equals(outcome) ? "RUNNING" : "FAILED";
        String lastSuccess = "SUCCEEDED".equals(outcome) ? stage : current.lastSuccessStage();
        runs.put(runId, new RunStore.RunSnapshot(
                runId, nextStatus, stage, lastSuccess, current.version() + 1, now));
        transitions.computeIfAbsent(runId, key -> new ArrayList<>())
                .add(stage + ":" + outcome + ":" + duration.toMillis());
        return true;
    }

    boolean markStalled(String runId, Instant now, Duration timeout) {
        RunStore.RunSnapshot current = runs.get(runId);
        if (current == null || !"RUNNING".equals(current.status())) {
            return false;
        }
        Instant heartbeat = current.lastHeartbeatAt();
        if (heartbeat == null || !heartbeat.isBefore(now.minus(timeout))) {
            return false;
        }
        runs.put(runId, new RunStore.RunSnapshot(
                runId, "STALLED", current.currentStage(), current.lastSuccessStage(),
                current.version() + 1, heartbeat));
        return true;
    }

    Optional<String> lastSuccessfulStage(String runId) {
        return findRun(runId).map(RunStore.RunSnapshot::lastSuccessStage).filter(value -> value != null);
    }

    int transitionCount(String runId) {
        return transitions.getOrDefault(runId, List.of()).size();
    }
}
