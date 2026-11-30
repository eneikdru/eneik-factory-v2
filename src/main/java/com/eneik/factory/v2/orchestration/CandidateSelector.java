package com.eneik.factory.v2.orchestration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Selects the next candidate work item.
 *
 * <p>Ordering is by descending effective weight, then by ascending id as a
 * deterministic tie-breaker. The weight itself is never recomputed here: it is
 * read from {@link Candidate#effectiveWeight()}, which delegates to the single
 * shared {@link EffectiveWeight} function.
 */
public final class CandidateSelector {

    private static final Comparator<Candidate> ORDER =
            Comparator.comparingDouble(Candidate::effectiveWeight).reversed()
                    .thenComparing(Candidate::id);

    /**
     * Selects the next candidate from the given pool.
     *
     * @param candidates the candidate pool, never {@code null}
     * @return the highest-ranked candidate, or empty when the pool is empty
     */
    public Optional<Candidate> selectNext(List<Candidate> candidates) {
        Objects.requireNonNull(candidates, "candidates must not be null");
        List<Candidate> copy = new ArrayList<>(candidates);
        copy.sort(ORDER);
        return copy.isEmpty() ? Optional.empty() : Optional.of(copy.get(0));
    }
}
