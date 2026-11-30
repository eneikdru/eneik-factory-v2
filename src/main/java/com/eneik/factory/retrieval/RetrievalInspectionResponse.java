package com.eneik.factory.retrieval;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Response body of the retrieval inspection endpoint.
 *
 * <p>{@code tieBreak} is a human-readable description of the deterministic
 * ordering rule applied to the ranked slots, so the operator UI can explain
 * why two slots with equal effective weight appear in the order they do.
 */
public final class RetrievalInspectionResponse {

    private final String runId;
    private final boolean weighted;
    private final String tieBreak;
    private final List<RankedSlotView> slots;

    public RetrievalInspectionResponse(
            String runId, boolean weighted, String tieBreak, List<RankedSlotView> slots) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.weighted = weighted;
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
        this.slots = Collections.unmodifiableList(Objects.requireNonNull(slots, "slots"));
    }

    public String getRunId() {
        return runId;
    }

    public boolean isWeighted() {
        return weighted;
    }

    public String getTieBreak() {
        return tieBreak;
    }

    public List<RankedSlotView> getSlots() {
        return slots;
    }
}
