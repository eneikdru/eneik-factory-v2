package com.eneik.factory.orchestration;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Selects the next candidate work item.
 *
 * <p>Ordering delegates exclusively to {@link Candidate#effectiveWeight()}, which in turn
 * delegates to {@link EffectiveWeight#of(String, double)}. No second formula exists here.</p>
 */
public final class CandidateSelector {

    private static final Comparator<Candidate> BY_WEIGHT_DESC =
            Comparator.comparingDouble(Candidate::effectiveWeight).reversed()
                    .thenComparing(Candidate::getId);

    private CandidateSelector() {
    }

    public static Optional<Candidate> selectNext(List<Candidate> candidates) {
        return candidates.stream().min(BY_WEIGHT_DESC.reversed());
    }
}
