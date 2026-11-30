package com.eneik.factory.retrieval;

import java.time.Instant;

/**
 * One row of the retrieval run history: the run id, its stable key, the
 * tie-break rule that was applied, and when it was created.
 */
public record RetrievalRunSummary(
        long runId,
        String runKey,
        String tieBreak,
        Instant createdAt) {
}
