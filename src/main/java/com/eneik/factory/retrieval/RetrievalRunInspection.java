package com.eneik.factory.retrieval;

import java.time.Instant;
import java.util.List;

/**
 * Full inspection payload for one retrieval run: the run header, the tie-break
 * description that was applied, and the ranked slots with their weights.
 */
public record RetrievalRunInspection(
        long runId,
        String runKey,
        String tieBreak,
        String status,
        Instant createdAt,
        List<RetrievalSelection> slots) {
}
