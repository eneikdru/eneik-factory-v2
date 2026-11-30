package com.eneik.factory.v2.persistence;

import java.time.Instant;
import java.util.List;

/**
 * Read-only access to run history for the inspection API.
 *
 * <p>Implementations must return runs ordered by {@code createdAt} descending,
 * then by {@code runId} descending. The secondary key makes the ordering a
 * total order, so the result is stable across repeated calls even when two
 * runs share a creation timestamp.</p>
 */
public interface RunHistoryStore {

    /**
     * @param limit maximum number of runs to return; must be positive
     * @return at most {@code limit} runs in stable order
     */
    List<RunSummary> findRecentRuns(int limit);

    /**
     * One run summary row.
     */
    final class RunSummary {

        private final String runId;
        private final String status;
        private final Instant createdAt;

        public RunSummary(String runId, String status, Instant createdAt) {
            this.runId = runId;
            this.status = status;
            this.createdAt = createdAt;
        }

        public String getRunId() {
            return runId;
        }

        public String getStatus() {
            return status;
        }

        public Instant getCreatedAt() {
            return createdAt;
        }
    }
}
