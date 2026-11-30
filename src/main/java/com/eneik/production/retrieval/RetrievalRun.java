package com.eneik.production.retrieval;

import java.util.Objects;

/**
 * Metadata for a single retrieval run.
 *
 * @param runId        unique run identifier
 * @param queryHash    hash of the query that produced the run
 * @param tieBreak     tie-break rule applied when weights were equal
 * @param degraded     true when a slot failed to load but the run completed
 * @param failedSlotId id of the slot that failed to load, or {@code null}
 */
public record RetrievalRun(
        String runId,
        String queryHash,
        String tieBreak,
        boolean degraded,
        String failedSlotId) {

    public RetrievalRun {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(queryHash, "queryHash");
        Objects.requireNonNull(tieBreak, "tieBreak");
        if (degraded && failedSlotId == null) {
            throw new IllegalArgumentException("degraded run must record failedSlotId");
        }
    }
}
