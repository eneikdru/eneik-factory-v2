package com.eneik.factory.data;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for run and stage-transition history.
 *
 * <p>Every mutating operation is expressed as a single guarded statement so
 * that concurrent writers cannot lose an update (compare-and-swap semantics).
 */
public interface RunStageTransitionRepository {

    /**
     * Atomically inserts a transition record and advances the run's last
     * successful stage in the same transaction. Returns the stored record.
     *
     * @throws DuplicateStageException if the (runId, stage) pair already exists
     */
    RunStageTransition recordTransition(
            String runId,
            String stage,
            RunStageTransition.Outcome outcome,
            long durationMillis,
            Instant recordedAt);

    /** All transitions of a run ordered by sequence number. */
    List<RunStageTransition> findByRunId(String runId);

    /** The last successfully completed stage of a run, if any. */
    Optional<String> lastSuccessfulStage(String runId);

    /** Creates the run row if absent; idempotent. */
    void ensureRun(String runId, Instant now);

    /** Records a heartbeat via a guarded update; returns rows affected. */
    int touchHeartbeat(String runId, Instant now);

    /**
     * Marks a run FAILED with a stall reason, but only if it is still RUNNING
     * and its heartbeat is older than {@code staleBefore}. Returns rows affected.
     */
    int markStalled(String runId, Instant staleBefore, String reason);

    /** Reads the run row. */
    Optional<RunState> findRun(String runId);
}
