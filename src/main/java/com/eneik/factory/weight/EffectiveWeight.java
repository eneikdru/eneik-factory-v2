package com.eneik.factory.weight;

/**
 * Immutable result of an effective-weight resolution.
 *
 * <p>Carries both the resolved weight and the term that decided it, so every
 * ranking consumer can explain the number it received.
 */
public final class EffectiveWeight {

    /** The term that determined the resolved weight. */
    public enum DecidingTerm {
        /** The raw product {@code baseWeight * multiplier} was below the ceiling. */
        PRODUCT,
        /** The tier ceiling clamped the raw product. */
        CAP
    }

    private final Tier tier;
    private final double multiplier;
    private final double weight;
    private final DecidingTerm decidingTerm;

    public EffectiveWeight(Tier tier, double multiplier, double weight, DecidingTerm decidingTerm) {
        this.tier = tier;
        this.multiplier = multiplier;
        this.weight = weight;
        this.decidingTerm = decidingTerm;
    }

    public Tier tier() {
        return tier;
    }

    public double multiplier() {
        return multiplier;
    }

    public double weight() {
        return weight;
    }

    public DecidingTerm decidingTerm() {
        return decidingTerm;
    }
}
