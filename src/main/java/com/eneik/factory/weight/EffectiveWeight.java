package com.eneik.factory.weight;

/**
 * Immutable result of an effective-weight resolution.
 *
 * <p>Carries the resolved weight together with the term that decided it, so
 * every ranking consumer can explain the number it received instead of
 * re-deriving the clamp logic locally.
 */
public final class EffectiveWeight {

    /** Which term of {@code min(base * multiplier, ceiling)} produced the value. */
    public enum DecidingTerm {
        /** The raw product {@code base * multiplier} was below the ceiling. */
        PRODUCT,
        /** The tier ceiling clamped the raw product. */
        CAP
    }

    private final Tier tier;
    private final double multiplier;
    private final double value;
    private final DecidingTerm decidingTerm;

    EffectiveWeight(Tier tier, double multiplier, double value, DecidingTerm decidingTerm) {
        this.tier = tier;
        this.multiplier = multiplier;
        this.value = value;
        this.decidingTerm = decidingTerm;
    }

    public Tier tier() {
        return tier;
    }

    public double multiplier() {
        return multiplier;
    }

    public double value() {
        return value;
    }

    public DecidingTerm decidingTerm() {
        return decidingTerm;
    }

    @Override
    public String toString() {
        return "EffectiveWeight{tier=" + tier
                + ", multiplier=" + multiplier
                + ", value=" + value
                + ", decidingTerm=" + decidingTerm + '}';
    }
}
