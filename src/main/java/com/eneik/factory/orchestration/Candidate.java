package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * A work item eligible for selection by the orchestration engine.
 */
public final class Candidate {

    private final String id;
    private final String tier;
    private final double rawWeight;

    public Candidate(String id, String tier, double rawWeight) {
        this.id = Objects.requireNonNull(id, "id");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.rawWeight = rawWeight;
    }

    public String id() {
        return id;
    }

    public String tier() {
        return tier;
    }

    public double rawWeight() {
        return rawWeight;
    }

    /**
     * Delegates to the single shared formula; never re-implements it.
     */
    public double effectiveWeight() {
        return EffectiveWeight.of(tier, rawWeight);
    }
}
