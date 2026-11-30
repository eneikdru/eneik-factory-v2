package com.eneik.factory.data;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service over the run history store.
 *
 * <p>The clock is injected so that stall detection and recorded timestamps are
 * deterministic in tests.
 */
public final class RunHistoryService {

    public static final String STALL_REASON = "stalled: no heartbeat within timeout";

    private final RunStageTransitionRepository repository;
    private final Clock clock;
    private final Duration heartbeatTimeout;

    public RunHistoryService(
            RunStageTransitionRepository repository, Clock clock, Duration heartbeatTimeout) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.heartbeatTimeout = Objects.requireNonNull(heartbeatTimeout, "heartbeatTimeout");
        if (heartbeatTimeout.isNegative() || heartbeatTimeout.isZero()) {
            throw new IllegalArgumentException("heartbeatTimeout must be positive");
        }
    }

    /** Records a completed stage in a single atomic write. */
    public RunStageTransition recordStage(
            String runId, String stage, RunStageTransition.Outcome outcome, long durationMillis) {
        repository.ensureRun(runId, clock.instant());
        return repository.recordTransition(runId, stage, outcome, durationMillis, clock.instant());
    }

    /** The stage a crashed run must resume from: the last successful one. */
    public Optional<String> resumeStage(String runId) {
        return repository.lastSuccessfulStage(runId);
    }

    /** Full ordered history of a run. */
    public List<RunStageTransition> history(String runId) {
        return repository.findByRunId(runId);
    }

    /** Sends a heartbeat for a running run. */
    public boolean heartbeat(String runId) {
        return repository.touchHeartbeat(runId, clock.instant()) > 0;
    }

    /**
     * Marks the run FAILED with a stall reason if its heartbeat is older than
     * the configured timeout. The decision and the write are one guarded
     * statement, so a concurrent heartbeat cannot be overwritten.
     */
    public boolean detectStall(String runId) {
        Instant staleBefore = clock.instant().minus(heartbeatTimeout);
        return repository.markStalled(runId, staleBefore, STALL_REASON) > 0;
    }

    public Optional<RunState> runState(String runId) {
        return repository.findRun(runId);
    }
}
