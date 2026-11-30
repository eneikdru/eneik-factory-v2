package com.eneik.factory.retrieval;

import java.time.Instant;

/**
 * One row of retrieval run history: the run id, its status, the tie-break rule
 * that was applied, and when it was created.
 */
public record RetrievalRunSummary(
        long runId,
        String runKey,
        String status,
        String tieBreak,
        Instant createdAt) {
}
