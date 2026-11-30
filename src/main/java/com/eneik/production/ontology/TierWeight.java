package com.eneik.production.ontology;

import java.util.Objects;

/**
 * Immutable weight metadata for one tier. The tier table is the single source of
 * truth for these numbers; no other class may repeat them.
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
     * Effective weight is capped by the tier's own maximum, so a T1 entity can
     * never outrank a T2 entity no matter how large the runtime multiplier is.
     */
    public double effectiveWeight(double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0 || Double.isNaN(runtimeMultiplier) || Double.isInfinite(runtimeMultiplier)) {
            throw new IllegalArgumentException("runtime_multiplier must be a finite non-negative number");
        }
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }

    @Override
    public String toString() {
        return "TierWeight{" + tier + ", base=" + baseWeight + ", max=" + maxWeight + "}";
    }
}
