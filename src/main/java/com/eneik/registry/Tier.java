package com.eneik.registry;

/**
 * Three-level weighting tier.
 *
 * <p>T3 (modern) outranks T2 (transitional) which outranks T1 (classical floor).
 * The base weight and hard ceiling are fixed per tier so no caller can invent
 * its own numbers.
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
