package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Selects the next candidate work item by descending effective weight.
 *
 * <p>Ordering is delegated entirely to {@link Candidate#effectiveWeight()}, which delegates to
 * {@link EffectiveWeight#of(String, double)}. Ties are broken by candidate id so selection is
 * deterministic and reproducible across runs.
 */
public final class CandidateSelector {

    private static final Comparator<Candidate> ORDER =
            Comparator.comparingDouble(Candidate::effectiveWeight)
                    .reversed()
                    .thenComparing(Candidate::id);

    public Optional<Candidate> selectNext(List<Candidate> candidates) {
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        List<Candidate> ordered = new ArrayList<>(candidates);
        ordered.sort(ORDER);
        return Optional.of(ordered.get(0));
    }
}
