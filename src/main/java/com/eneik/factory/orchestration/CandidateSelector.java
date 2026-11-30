package com.eneik.factory.orchestration;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Selects the next work item by descending effective_weight.
 *
 * <p>This is the only ordering rule in the codebase. Ties are broken by id
 * ascending so the result is deterministic for a fixed input list.
 */
public final class CandidateSelector {

    private static final Comparator<WorkItem> BY_WEIGHT_DESC_THEN_ID =
            Comparator.comparingDouble(WorkItem::getEffectiveWeight).reversed()
                    .thenComparing(WorkItem::getId);

    private CandidateSelector() {
    }

    public static Optional<WorkItem> selectNext(List<WorkItem> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        return candidates.stream().min(BY_WEIGHT_DESC_THEN_ID);
    }
}
