package com.eneik.factory.weight;

/**
 * The outcome of resolving an effective weight, including which term decided it.
 *
 * <p>Immutable value object. {@link #decidedBy()} answers the acceptance
 * requirement that the response states whether the product or the cap won.
 */
public final class EffectiveWeightResolution {

    /** Which term determined the final effective weight. */
    public enum DecidingTerm {
        /** The raw product base * multiplier was below the ceiling. */
        PRODUCT,
        /** The ceiling clamped the raw product. */
        CAP
    }

    private final Tier tier;
    private final double multiplier;
    private final double rawProduct;
    private final double effectiveWeight;
    private final DecidingTerm decidedBy;

    public EffectiveWeightResolution(
            Tier tier,
            double multiplier,
            double rawProduct,
            double effectiveWeight,
            DecidingTerm decidedBy) {
        this.tier = tier;
        this.multiplier = multiplier;
        this.rawProduct = rawProduct;
        this.effectiveWeight = effectiveWeight;
        this.decidedBy = decidedBy;
    }

    public Tier tier() {
        return tier;
    }

    public double multiplier() {
        return multiplier;
    }

    public double rawProduct() {
        return rawProduct;
    }

    public double effectiveWeight() {
        return effectiveWeight;
    }

    public DecidingTerm decidedBy() {
        return decidedBy;
    }
}
