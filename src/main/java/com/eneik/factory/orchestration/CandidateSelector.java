package com.eneik.factory.orchestration;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Selects the next candidate by descending effective weight, then ascending sequence.
 *
 * <p>Ordering delegates entirely to {@link Candidate#effectiveWeight()}, which in turn
 * delegates to the single shared {@link EffectiveWeight#of}. No second weighting
 * formula exists here.
 */
public final class CandidateSelector {

    private static final Comparator<Candidate> ORDER =
            Comparator.comparingDouble(Candidate::effectiveWeight).reversed()
                    .thenComparingLong(Candidate::sequence);

    public Optional<Candidate> selectNext(List<Candidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        return candidates.stream().min(ORDER);
    }
}
