package com.eneik.factory.weight;

/**
 * Weight tier with a fixed base weight and a hard ceiling.
 *
 * <p>The ceiling is a rigid designator: it is the same value in every context and
 * cannot be overridden by a multiplier. T1 is the classical floor and its ceiling
 * is absolute (1.5); T2 and T3 are transitional/modern layers with their own caps.
 */
public enum Tier {
    T1(1.0d, 1.5d),
    T2(2.5d, 4.0d),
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
