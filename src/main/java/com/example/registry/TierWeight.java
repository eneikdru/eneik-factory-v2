package com.example.registry;

import java.util.Objects;

/**
 * Immutable base/maximum weight pair for a single tier.
 */
public final class TierWeight {

    private final String tier;
    private final double baseWeight;
    private final double maxWeight;

    public TierWeight(String tier, double baseWeight, double maxWeight) {
        this.tier = Objects.requireNonNull(tier, "tier must not be null");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }
}
