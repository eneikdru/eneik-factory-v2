package com.eneik.factory.orchestration;

import java.util.Optional;

/**
 * Persistence port for runs. All state writes must be atomically guarded by the
 * expected current state (compare-and-set), never a plain read-then-save.
 */
public interface RunRepository {

    /**
     * Atomically transitions a run from {@code expected} to {@code target}.
     *
     * @return true if exactly one row was updated; false if the row was not in
     *         {@code expected} (concurrent change) or does not exist
     */
    boolean compareAndSetState(String runId, RunState expected, RunState target);

    Optional<RunState> findState(String runId);

    void recordAttempt(String runId, StageAttempt attempt);
}
