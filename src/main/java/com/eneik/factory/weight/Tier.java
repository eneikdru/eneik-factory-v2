package com.eneik.factory.weight;

/**
 * Weight tier with a rigid base weight and a rigid ceiling.
 *
 * <p>The ceiling is the hard upper bound for any effective weight computed for
 * this tier. It is part of the tier's identity and must not be overridden by
 * callers.
 */
public enum Tier {

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(5.0d, 8.0d),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(2.5d, 4.0d),

    /** Classical floor: base 1.0, hard ceiling 1.5. */
    T1(1.0d, 1.5d);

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
