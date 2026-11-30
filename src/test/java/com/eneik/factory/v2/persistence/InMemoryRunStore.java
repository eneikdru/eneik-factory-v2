package com.eneik.factory.v2.persistence;

import com.eneik.factory.v2.persistence.RunStore.CasResult;
import com.eneik.factory.v2.persistence.RunStore.RunStatus;
import com.eneik.factory.v2.persistence.RunStore.StageOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic in-memory double mirroring {@link RunStore} semantics for tests.
 *
 * <p>Not a production path: it exists so the persistence contract can be verified
 * without a live database, keeping the test reproducible and seed-free.
 */
final class InMemoryRunStore {

    private final Map<UUID, RunStatus> statuses = new HashMap<>();
    private final Map<UUID, String> lastSuccess = new HashMap<>();
    private final Map<UUID, String> failureReasons = new HashMap<>();
    private final Set<String> transitions = new HashSet<>();

    void createRun(UUID runId, Instant now) {
        statuses.putIfAbsent(runId, RunStatus.PENDING);
    }

    boolean recordTransition(
            UUID runId, String stage, int attempt, StageOutcome outcome,
            Duration duration, Instant recordedAt) {
        String key = runId + "|" + stage + "|" + attempt;
        if (!transitions.add(key)) {
            return false;
        }
        if (outcome == StageOutcome.SUCCEEDED && statuses.get(runId) == RunStatus.RUNNING) {
            lastSuccess.put(runId, stage);
        }
        return true;
    }

    CasResult transitionStatus(UUID runId, RunStatus expected, RunStatus next, Instant now) {
        RunStatus current = statuses.get(runId);
        if (current == null) {
            return CasResult.NOT_FOUND;
        }
        if (current != expected) {
            return CasResult.CONFLICT;
        }
        statuses.put(runId, next);
        return CasResult.APPLIED;
    }

    CasResult markStalled(UUID runId, Instant now) {
        RunStatus current = statuses.get(runId);
        if (current == null) {
            return CasResult.NOT_FOUND;
        }
        if (current != RunStatus.RUNNING) {
            return CasResult.CONFLICT;
        }
        statuses.put(runId, RunStatus.STALLED);
        failureReasons.put(runId, "STALL_TIMEOUT");
        return CasResult.APPLIED;
    }

    Optional<String> lastSuccessfulStage(UUID runId) {
        return Optional.ofNullable(lastSuccess.get(runId));
    }

    RunStatus status(UUID runId) {
        return statuses.get(runId);
    }

    Optional<String> failureReason(UUID runId) {
        return Optional.ofNullable(failureReasons.get(runId));
    }

    int transitionCount(UUID runId) {
        int count = 0;
        for (String key : transitions) {
            if (key.startsWith(runId.toString() + "|")) {
                count++;
            }
        }
        return count;
    }
}
