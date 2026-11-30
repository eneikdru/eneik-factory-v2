package com.eneik.factory.orchestration;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Selects the next candidate work item by the shared effective-weight function.
 *
 * <p>Ordering is descending by {@link EffectiveWeight#of} and, on ties, ascending by the
 * rigid candidate id so selection is deterministic. This class contains no weight formula
 * of its own.
 */
public final class CandidateSelector {

    private static final Comparator<Candidate> ORDER = Comparator
            .comparingDouble((Candidate c) -> EffectiveWeight.of(c.tier(), c.bonus())).reversed()
            .thenComparing(Candidate::id);

    private CandidateSelector() {
    }

    /**
     * Returns the highest-weighted candidate.
     *
     * @param candidates the candidates to rank, never {@code null}
     * @return the selected candidate, or empty when no candidate is available
     */
    public static Optional<Candidate> selectNext(List<Candidate> candidates) {
        Objects.requireNonNull(candidates, "candidates must not be null");
        return candidates.stream().min(ORDER);
    }

    /**
     * A candidate work item.
     *
     * @param id    the rigid candidate identifier, used as the deterministic tie-breaker
     * @param tier  the weight tier of the candidate
     * @param bonus the calibration bonus of the candidate
     */
    public record Candidate(String id, EffectiveWeight.Tier tier, double bonus) {
        public Candidate {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(tier, "tier must not be null");
        }
    }
}
