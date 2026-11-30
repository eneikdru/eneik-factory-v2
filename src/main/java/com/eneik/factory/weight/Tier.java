package com.eneik.factory.weight;

/**
 * Weight tier hierarchy for the weighted pattern engine.
 *
 * <p>T3 (modern entities) outranks T2 (transitional) which outranks T1 (classical floor).
 * Each tier carries a base weight and a hard ceiling that no multiplier may exceed.
 */
public enum Tier {

    /** Classical floor: base 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d),

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(5.0d, 8.0d);

    private final double baseWeight;
    private final double ceiling;

    Tier(double baseWeight, double ceiling) {
        this.baseWeight = baseWeight;
        this.ceiling = ceiling;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceiling() {
        return ceiling;
    }
}
