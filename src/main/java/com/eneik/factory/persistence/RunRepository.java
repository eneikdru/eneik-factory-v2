package com.eneik.factory.persistence;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence boundary for run and stage-transition history.
 *
 * <p>All state-changing operations are expressed as guarded single statements so that a
 * concurrent writer can never resurrect or duplicate finished work (no read-then-save).</p>
 */
public interface RunRepository {

    /** Creates a run in {@link RunStatus#RUNNING}. Idempotent: an existing run is left untouched. */
    void createRun(String runId, Instant now);

    /**
     * Atomically records a stage transition and advances the run's current stage.
     *
     * @return {@code true} if the transition was stored, {@code false} if a transition for the
     *         same (runId, stage) already exists (compare-and-swap rejected the write).
     */
    boolean recordTransition(StageTransition transition);

    /** Returns the last successfully recorded stage, if any. */
    Optional<StageTransition> lastSuccessfulStage(String runId);

    /** Returns the full ordered transition history of a run. */
    List<StageTransition> history(String runId);

    /** Records a heartbeat for a running run. */
    boolean heartbeat(String runId, Instant now);

    /**
     * Marks a run FAILED with the given reason, guarded by the expected current status.
     *
     * @return {@code true} if the row was updated, {@code false} if the status no longer matched.
     */
    boolean markFailed(String runId, RunStatus expected, String reason, Instant now);

    /**
     * Marks every RUNNING run whose last heartbeat is older than {@code timeout} as FAILED
     * with a stall reason.
     *
     * @return the ids of the runs that were marked failed.
     */
    List<String> markStalledRuns(Duration timeout, Instant now);

    /** Returns the persisted status of a run. */
    Optional<RunStatus> status(String runId);
}
