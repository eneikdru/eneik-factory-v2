package com.eneik.factory.retrieval;

import java.time.Instant;

/** One row of the retrieval run history listing. */
public record RetrievalRunSummary(
        long runId,
        String runKey,
        String status,
        String tieBreak,
        String degradedReason,
        Instant createdAt) {
}
