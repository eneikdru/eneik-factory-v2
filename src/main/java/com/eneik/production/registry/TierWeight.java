package com.eneik.production.registry;

import java.util.Objects;

/**
 * Immutable base/maximum weight pair for a single tier.
 */
public final class TierWeight {

    private final Tier tier;
    private final double baseWeight;
    private final double maxWeight;

    public TierWeight(Tier tier, double baseWeight, double maxWeight) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public Tier tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }

    @Override
    public String toString() {
        return "TierWeight{" + tier.name() + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
