package com.eneik.factory.registry;

/**
 * Three-tier weighting layer. T3 (modern) outranks T2 (transitional) which
 * outranks T1 (classical floor). Each tier carries its own base weight and a
 * hard ceiling that no calibration may exceed.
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
