package com.eneik.factory.retrieval;

import java.util.Objects;

/**
 * One persisted retrieval decision: which slot was selected, with which
 * effective weight, and which tie-break rule resolved the ordering.
 *
 * <p>Immutable value object. The component order is the canonical
 * constructor order used by {@link RetrievalTelemetryRepository}.</p>
 */
public record RetrievalSelection(
        String runId,
        String slotId,
        double effectiveWeight,
        String tieBreak,
        boolean degraded,
        String failedSlotId) {

    public RetrievalSelection {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(slotId, "slotId");
        Objects.requireNonNull(tieBreak, "tieBreak");
        if (Double.isNaN(effectiveWeight) || Double.isInfinite(effectiveWeight)) {
            throw new IllegalArgumentException("effectiveWeight must be finite: " + effectiveWeight);
        }
    }

    /** Selection recorded for a healthy slot load. */
    public static RetrievalSelection selected(
            String runId, String slotId, double effectiveWeight, String tieBreak) {
        return new RetrievalSelection(runId, slotId, effectiveWeight, tieBreak, false, null);
    }

    /** Selection recorded for a run whose slot load failed; run is degraded, not failed. */
    public static RetrievalSelection degraded(
            String runId, String slotId, double effectiveWeight, String tieBreak, String failedSlotId) {
        return new RetrievalSelection(runId, slotId, effectiveWeight, tieBreak, true, failedSlotId);
    }
}
