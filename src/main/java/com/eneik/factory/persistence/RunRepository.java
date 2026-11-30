package com.eneik.factory.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Storage contract for runs and their authoritative stage-transition history. */
public interface RunRepository {

    /** Creates a new RUNNING run at version 0. */
    RunRecord createRun(String runId, Instant now);

    Optional<RunRecord> findRun(String runId);

    /**
     * Records a completed stage and advances the run pointer in one atomic write.
     *
     * @return the run row after the transition
     * @throws ConcurrentTransitionException if the run was modified by another writer first
     */
    RunRecord recordTransition(
            String runId,
            long expectedVersion,
            String stage,
            StageOutcome outcome,
            long durationMs,
            Instant now);

    /** Refreshes the heartbeat of a RUNNING run; returns false if the run is no longer RUNNING. */
    boolean heartbeat(String runId, Instant now);

    /**
     * Marks every RUNNING run whose heartbeat is older than {@code timeout} as STALLED.
     *
     * @return ids of the runs that were marked stalled by this call
     */
    List<String> markStalledRuns(Instant now, java.time.Duration timeout);

    /** Full transition history of a run, ordered by sequence number. */
    List<StageTransition> history(String runId);

    /** Last stage recorded with outcome SUCCEEDED, if any. */
    Optional<String> lastSuccessfulStage(String runId);
}
