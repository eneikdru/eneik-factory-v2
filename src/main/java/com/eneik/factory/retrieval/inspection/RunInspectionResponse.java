package com.eneik.factory.retrieval.inspection;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Response body for the retrieval inspection endpoint.
 *
 * <p>{@code tieBreak} is a human-readable description of the deterministic rule used
 * to order slots whose effective weight is equal, so the operator UI can explain the
 * ranking instead of merely displaying it.</p>
 */
public final class RunInspectionResponse {

    private final String runId;
    private final String tieBreak;
    private final List<RankedSlotView> slots;

    public RunInspectionResponse(String runId, String tieBreak, List<RankedSlotView> slots) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
        this.slots = Collections.unmodifiableList(Objects.requireNonNull(slots, "slots"));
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
