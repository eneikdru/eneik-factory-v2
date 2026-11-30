package com.example.inspector.weights;

import java.util.Objects;

/**
 * Immutable weight definition for a single entity tier.
 *
 * <p>The base weight is the nominal contribution of the tier; the max weight is the hard
 * ceiling that no runtime multiplier may exceed. Both values originate from the single
 * tier configuration source and are never duplicated as literals elsewhere.
 */
public final class TierWeight {

    private final String tier;
    private final double baseWeight;
    private final double maxWeight;

    public TierWeight(String tier, double baseWeight, double maxWeight) {
        this.tier = Objects.requireNonNull(tier, "tier");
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

    /**
     * Effective weight for a runtime multiplier, clamped to the tier's hard ceiling.
     * A non-positive or non-finite multiplier is rejected rather than silently coerced.
     */
    public double effectiveWeight(double runtimeMultiplier) {
        if (!Double.isFinite(runtimeMultiplier) || runtimeMultiplier <= 0.0) {
            throw new IllegalArgumentException(
                    "runtime multiplier must be finite and positive for tier " + tier);
        }
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }

    @Override
    public String toString() {
        return "TierWeight{tier=" + tier + ", baseWeight=" + baseWeight
                + ", maxWeight=" + maxWeight + '}';
    }
}
