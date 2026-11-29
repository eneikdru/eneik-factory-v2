package com.eneik.generated.retrieval;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The audit record of a single retrieval run: everything needed afterwards to explain why a
 * particular set of slots was chosen, and whether the run was complete.
 *
 * <p>The selection list is put into one canonical order at construction time - descending
 * effective weight, then ascending rank position, then ascending slot id - so a stored run always
 * reads back the same way and no caller can reorder history (Church: the transformation is
 * invariant with respect to the order it was handed).
 *
 * <p>A run is {@link #degraded()} exactly when at least one slot failed to load. That is a
 * distinct outcome from a failed run: the successful selections are still recorded and still
 * usable, the incompleteness is just visible.
 */
public record RetrievalRunRecord(
        String runId,
        Instant createdAt,
        String tieBreak,
        List<RetrievalSelection> selections,
        Set<String> failedSlotIds) {

    /**
     * The tie-break string used by the canonical ordering below. Stored with the run so a later
     * calibration reads the rule that was actually applied instead of assuming today's rule.
     */
    public static final String TIE_BREAK_WEIGHT_DESC_RANK_ASC =
            "EFFECTIVE_WEIGHT_DESC_RANK_ASC_SLOT_ID_ASC";

    private static final Comparator<RetrievalSelection> CANONICAL_ORDER =
            Comparator.comparingDouble(RetrievalSelection::effectiveWeight).reversed()
                    .thenComparingInt(RetrievalSelection::rankPosition)
                    .thenComparing(RetrievalSelection::slotId);

    public RetrievalRunRecord {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        Objects.requireNonNull(createdAt, "createdAt");
        if (tieBreak == null || tieBreak.isBlank()) {
            throw new IllegalArgumentException("tieBreak must not be blank");
        }
        Objects.requireNonNull(selections, "selections");

        List<RetrievalSelection> ordered = new ArrayList<>(selections);
        for (RetrievalSelection selection : ordered) {
            Objects.requireNonNull(selection, "selection");
        }
        ordered.sort(CANONICAL_ORDER);

        Set<String> selectedSlotIds = new HashSet<>();
        for (RetrievalSelection selection : ordered) {
            if (!selectedSlotIds.add(selection.slotId())) {
                throw new IllegalArgumentException("slot " + selection.slotId() + " selected more than once");
            }
        }

        Set<String> failed = Set.copyOf(Objects.requireNonNull(failedSlotIds, "failedSlotIds"));
        for (String failedSlotId : failed) {
            Objects.requireNonNull(failedSlotId, "failedSlotId");
            if (selectedSlotIds.contains(failedSlotId)) {
                throw new IllegalArgumentException(
                        "slot " + failedSlotId + " cannot be both selected and failed in the same run");
            }
        }

        selections = List.copyOf(ordered);
        failedSlotIds = failed;
    }

    /**
     * {@code true} when the run completed with at least one slot that could not be loaded. Such a
     * run is recorded, not rejected.
     */
    public boolean degraded() {
        return !failedSlotIds.isEmpty();
    }

    /** Selections in canonical order (descending effective weight). */
    @Override
    public List<RetrievalSelection> selections() {
        return selections;
    }
}
