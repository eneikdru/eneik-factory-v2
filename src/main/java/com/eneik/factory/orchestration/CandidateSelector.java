package com.eneik.factory.orchestration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Selects the next candidate work item by descending effective_weight.
 * Delegates entirely to {@link EffectiveWeight}; holds no formula of its own.
 */
public final class CandidateSelector {

    /**
     * A candidate work item.
     */
    public static final class Candidate {
        private final String id;
        private final String tier;
        private final double rawScore;

        public Candidate(String id, String tier, double rawScore) {
            this.id = Objects.requireNonNull(id, "id");
            this.tier = Objects.requireNonNull(tier, "tier");
            this.rawScore = rawScore;
        }

        public String getId() {
            return id;
        }

        public String getTier() {
            return tier;
        }

        public double getRawScore() {
            return rawScore;
        }

        public double effectiveWeight() {
            return EffectiveWeight.of(tier, rawScore);
        }
    }

    private CandidateSelector() {
    }

    /**
     * Returns candidates ordered by descending effective_weight, ties broken by id ascending
     * so ordering is deterministic.
     */
    public static List<Candidate> order(List<Candidate> candidates) {
        Objects.requireNonNull(candidates, "candidates");
        List<Candidate> ordered = new ArrayList<>(candidates);
        ordered.sort(Comparator
                .comparingDouble(Candidate::effectiveWeight).reversed()
                .thenComparing(Candidate::getId));
        return ordered;
    }

    /**
     * Returns the next candidate, or null when the list is empty.
     */
    public static Candidate next(List<Candidate> candidates) {
        List<Candidate> ordered = order(candidates);
        return ordered.isEmpty() ? null : ordered.get(0);
    }
}
