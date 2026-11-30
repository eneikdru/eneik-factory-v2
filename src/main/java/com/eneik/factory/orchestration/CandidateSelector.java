package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Orders candidate work items using the single shared {@link EffectiveWeight} function
 * (ADR-003 section 4). Ties are broken by candidate id so the ordering is total.
 */
public final class CandidateSelector {

    private static final Comparator<Candidate> ORDERING =
            Comparator.comparingDouble(EffectiveWeight::of)
                    .reversed()
                    .thenComparing(Candidate::getId);

    private CandidateSelector() {
    }

    /**
     * Returns the candidates ordered by descending effective weight, ties broken by id.
     */
    public static List<Candidate> order(List<Candidate> candidates) {
        if (candidates == null) {
            throw new IllegalArgumentException("candidates must not be null");
        }
        List<Candidate> ordered = new ArrayList<>(candidates);
        ordered.sort(ORDERING);
        return ordered;
    }

    /**
     * Returns the next candidate to process, or {@code null} when there are none.
     */
    public static Candidate selectNext(List<Candidate> candidates) {
        List<Candidate> ordered = order(candidates);
        return ordered.isEmpty() ? null : ordered.get(0);
    }
}
