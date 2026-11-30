package com.eneik.factory.data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory implementation of {@link RunStageTransitionRepository}.
 *
 * <p>All mutating methods are synchronized, which gives the same
 * compare-and-swap guarantee the SQL implementation gets from guarded
 * UPDATE ... WHERE statements. This class exists so the persistence
 * contract can be verified without a live database.
 */
public final class InMemoryRunStageTransitionRepository
        implements RunStageTransitionRepository {

    private final AtomicLong idSequence = new AtomicLong(0L);
    private final Map<String, List<RunStageTransition>> transitions = new LinkedHashMap<>();
    private final Map<String, RunState> runs = new LinkedHashMap<>();

    @Override
    public synchronized RunStageTransition recordTransition(
            String runId,
            String stage,
            RunStageTransition.Outcome outcome,
            long durationMillis,
            Instant recordedAt) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(recordedAt, "recordedAt");

        List<RunStageTransition> existing =
                transitions.computeIfAbsent(runId, key -> new ArrayList<>());
        for (RunStageTransition prior : existing) {
            if (prior.stage().equals(stage)) {
                throw new DuplicateStageException(runId, stage);
            }
        }

        long sequenceNo = existing.size();
        RunStageTransition stored = new RunStageTransition(
                idSequence.incrementAndGet(),
                runId,
                stage,
                outcome,
                durationMillis,
                sequenceNo,
                recordedAt);
        existing.add(stored);

        RunState current = runs.get(runId);
        String lastSuccess = current == null ? null : current.lastSuccessStage();
        if (outcome == RunStageTransition.Outcome.SUCCEEDED) {
            lastSuccess = stage;
        }
        long version = current == null ? 0L : current.version() + 1L;
        RunState.Status status = current == null ? RunState.Status.RUNNING : current.status();
        String reason = current == null ? null : current.failureReason();
        runs.put(runId, new RunState(runId, lastSuccess, recordedAt, status, reason, version));
        return stored;
    }

    @Override
    public synchronized List<RunStageTransition> findByRunId(String runId) {
        List<RunStageTransition> existing = transitions.get(runId);
        if (existing == null) {
            return List.of();
        }
        List<RunStageTransition> copy = new ArrayList<>(existing);
        copy.sort(Comparator.comparingLong(RunStageTransition::sequenceNo));
        return List.copyOf(copy);
    }

    @Override
    public synchronized Optional<String> lastSuccessfulStage(String runId) {
        RunState state = runs.get(runId);
        if (state == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(state.lastSuccessStage());
    }

    @Override
    public synchronized void ensureRun(String runId, Instant now) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(now, "now");
        runs.computeIfAbsent(
                runId,
                key -> new RunState(key, null, now, RunState.Status.RUNNING, null, 0L));
    }

    @Override
    public synchronized int touchHeartbeat(String runId, Instant now) {
        RunState current = runs.get(runId);
        if (current == null || current.status() != RunState.Status.RUNNING) {
            return 0;
        }
        runs.put(
                runId,
                new RunState(
                        runId,
                        current.lastSuccessStage(),
                        now,
                        current.status(),
                        current.failureReason(),
                        current.version() + 1L));
        return 1;
    }

    @Override
    public synchronized int markStalled(String runId, Instant staleBefore, String reason) {
        RunState current = runs.get(runId);
        if (current == null) {
            return 0;
        }
        if (current.status() != RunState.Status.RUNNING) {
            return 0;
        }
        if (!current.lastHeartbeatAt().isBefore(staleBefore)) {
            return 0;
        }
        runs.put(
                runId,
                new RunState(
                        runId,
                        current.lastSuccessStage(),
                        current.lastHeartbeatAt(),
                        RunState.Status.FAILED,
                        reason,
                        current.version() + 1L));
        return 1;
    }

    @Override
    public synchronized Optional<RunState> findRun(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }
}
