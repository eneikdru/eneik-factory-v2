package com.eneik.factory.weight;

/**
 * Weight tier with a rigid base weight and a hard ceiling.
 * The ceiling is an invariant: no multiplier may push effective weight above it.
 */
public enum Tier {
    T3(5.0, 8.0),
    T2(2.5, 4.0),
    T1(1.0, 1.5);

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
