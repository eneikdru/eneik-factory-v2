package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Selects the next candidate work item using the shared effective_weight ordering.
 *
 * <p>Ties are broken by id so selection is deterministic and reproducible.
 */
public final class CandidateSelector {

    private static final Comparator<CandidateWorkItem> ORDER =
            Comparator.comparingDouble(CandidateWorkItem::effectiveWeight)
                    .thenComparing(CandidateWorkItem::id)
                    .reversed();

    private CandidateSelector() {
    }

    /**
     * Returns the highest-weight candidate, or empty when none are supplied.
     */
    public static Optional<CandidateWorkItem> selectNext(List<CandidateWorkItem> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        List<CandidateWorkItem> copy = new ArrayList<>(candidates);
        copy.sort(ORDER);
        return Optional.of(copy.get(0));
    }
}
