package com.eneik.factory.runs;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Application-level facade over {@link RunHistoryRepository}.
 *
 * <p>All time comes from an injectable {@link Clock} so tests are deterministic.
 */
public class RunHistoryService {

    private final RunHistoryRepository repository;
    private final Clock clock;

    public RunHistoryService(RunHistoryRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public void startRun(UUID runId) {
        repository.insertRun(runId, clock.instant());
    }

    /**
     * Records a completed stage. The write is atomic: the run row is advanced and
     * the transition row inserted in one transaction, guarded by compare-and-swap
     * on {@link RunStatus#RUNNING}.
     */
    public StageTransition completeStage(UUID runId, String stage, StageOutcome outcome, long durationMillis) {
        return repository.recordTransition(
                runId, stage, outcome, durationMillis, RunStatus.RUNNING, clock.instant());
    }

    /**
     * Resolves the stage a crashed run should resume from: the last successfully
     * recorded stage, or empty if no stage has completed yet.
     */
    public Optional<String> resumeStage(UUID runId) {
        return repository.lastSuccessfulStage(runId);
    }

    public List<StageTransition> history(UUID runId) {
        return repository.transitions(runId);
    }

    /**
     * Marks every RUNNING run whose heartbeat is older than {@code timeout} as
     * FAILED with a stall reason. Returns the ids actually transitioned.
     */
    public List<UUID> detectAndFailStalledRuns(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        Instant now = clock.instant();
        Instant threshold = now.minus(timeout);
        List<UUID> stalled = repository.findStalledRuns(threshold);
        List<UUID> failed = new java.util.ArrayList<>();
        for (UUID runId : stalled) {
            if (repository.markFailedIfRunning(runId, "stalled: no heartbeat within " + timeout, now)) {
                failed.add(runId);
            }
        }
        return failed;
    }

    public boolean completeRun(UUID runId) {
        return repository.markCompletedIfRunning(runId, clock.instant());
    }
}
