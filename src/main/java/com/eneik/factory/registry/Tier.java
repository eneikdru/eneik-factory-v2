package com.eneik.factory.registry;

/**
 * Weight tier of a coded entity.
 *
 * <p>The three tiers form the weighted-pattern system: T3 (modern) outranks the
 * transitional T2 layer, which outranks the classical floor T1. Each tier carries
 * its own base weight and hard ceiling.
 */
public enum Tier {

    T1(1.0, 1.5),
    T2(2.5, 4.0),
    T3(5.0, 8.0);

    private final double baseWeight;
    private final double weightCeiling;

    Tier(double baseWeight, double weightCeiling) {
        this.baseWeight = baseWeight;
        this.weightCeiling = weightCeiling;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double weightCeiling() {
        return weightCeiling;
    }
}
