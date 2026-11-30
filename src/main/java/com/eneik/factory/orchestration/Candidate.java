package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * A candidate work item that the engine may select next.
 */
public final class Candidate {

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
