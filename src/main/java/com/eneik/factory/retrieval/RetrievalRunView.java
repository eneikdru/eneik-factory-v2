package com.eneik.factory.retrieval;

import java.util.List;

/**
 * Inspection view of one retrieval run: its ranked slots plus the tie-break
 * rule that produced the ranking.
 */
public record RetrievalRunView(
        long runId,
        String runKey,
        String status,
        String tieBreak,
        String degradedReason,
        List<RetrievalSelection> slots) {

    public RetrievalRunView {
        if (slots == null) {
            slots = List.of();
        } else {
            slots = List.copyOf(slots);
        }
    }
}
