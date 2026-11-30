package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * A candidate work item that the engine may select next.
 */
public final class Candidate {

    private final String id;
    private final CandidateTier tier;
    private final double baseWeight;

    public Candidate(String id, CandidateTier tier, double baseWeight) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("id must not be empty");
        }
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        if (baseWeight < 0.0) {
            throw new IllegalArgumentException("baseWeight must be >= 0");
        }
        this.id = id;
        this.tier = tier;
        this.baseWeight = baseWeight;
    }

    public String getId() {
        return id;
    }

    public CandidateTier getTier() {
        return tier;
    }

    public double getBaseWeight() {
        return baseWeight;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Candidate)) {
            return false;
        }
        Candidate that = (Candidate) other;
        return Double.compare(baseWeight, that.baseWeight) == 0
                && id.equals(that.id)
                && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, tier, baseWeight);
    }

    @Override
    public String toString() {
        return "Candidate{" + id + ", " + tier + ", baseWeight=" + baseWeight + '}';
    }
}
