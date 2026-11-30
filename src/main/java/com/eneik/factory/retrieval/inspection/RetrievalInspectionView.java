package com.eneik.factory.retrieval.inspection;

import java.util.List;
import java.util.Objects;

/**
 * Response body for a single run's retrieval inspection.
 *
 * <p>{@code tieBreak} is a human-readable description of the deterministic
 * ordering rule applied after effective weight, so the operator UI can explain
 * why two equally weighted slots appear in the order they do.
 */
public final class RetrievalInspectionView {

    private final String runId;
    private final String tieBreak;
    private final List<RankedSlotView> slots;

    public RetrievalInspectionView(String runId, String tieBreak, List<RankedSlotView> slots) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
        this.slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
    }

    public String getRunId() {
        return runId;
    }

    public String getTieBreak() {
        return tieBreak;
    }

    public List<RankedSlotView> getSlots() {
        return slots;
    }
}
