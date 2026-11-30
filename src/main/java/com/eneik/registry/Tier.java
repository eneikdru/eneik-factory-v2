package com.eneik.registry;

/**
 * Weight tier of a coded entity.
 *
 * <p>Three-tier weighting: T3 (modern, base 5.0, ceiling 8.0) outranks the
 * transitional T2 (2.5, ceiling 4.0) and the classical floor T1 (1.0, hard
 * ceiling 1.5).</p>
 */
public enum Tier {

    T1(1.0, 1.5),
    T2(2.5, 4.0),
    T3(5.0, 8.0);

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
