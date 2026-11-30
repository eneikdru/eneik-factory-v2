package com.eneik.registry;

/**
 * Three-level weighting tier. Base weight and hard ceiling are fixed per tier so
 * that T3 has decisive priority over T2, and T2 over the classical floor T1.
 */
public enum Tier {

    T3(5.0, 8.0),
    T2(2.5, 4.0),
    T1(1.0, 1.5);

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
