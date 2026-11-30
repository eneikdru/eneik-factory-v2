package com.eneik.factory.retrieval;

import java.time.Instant;
import java.util.List;

/**
 * Full inspection payload for a single retrieval run: the ranked slots with
 * their weights plus the tie-break description that was applied.
 *
 * @param runId           generated run id
 * @param runKey          stable caller-supplied run key
 * @param status          COMPLETED or DEGRADED
 * @param tieBreak        the tie-break rule applied, may be null
 * @param degradedReason  why the run is degraded, null when COMPLETED
 * @param createdAt       creation timestamp
 * @param slots           ranked slots, highest effective weight first
 */
public record RetrievalRunInspection(
        long runId,
        String runKey,
        String status,
        String tieBreak,
        String degradedReason,
        Instant createdAt,
        List<RetrievalSlotView> slots) {

    public RetrievalRunInspection {
        slots = slots == null ? List.of() : List.copyOf(slots);
    }
}
