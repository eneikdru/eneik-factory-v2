package com.eneik.factory.orchestration;

import java.util.Objects;

/** A work item eligible for selection by the orchestration engine. */
public final class Candidate {

    private final String id;
    private final EffectiveWeight.Tier tier;
    private final double qualityFactor;

    public Candidate(String id, EffectiveWeight.Tier tier, double qualityFactor) {
        this.id = Objects.requireNonNull(id, "id");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.qualityFactor = qualityFactor;
    }

    public String getId() {
        return id;
    }

    public EffectiveWeight.Tier getTier() {
        return tier;
    }

    public double getQualityFactor() {
        return qualityFactor;
    }

    public double effectiveWeight() {
        return EffectiveWeight.of(tier, qualityFactor);
    }
}
