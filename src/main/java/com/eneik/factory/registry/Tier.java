package com.eneik.factory.registry;

/**
 * Three-tier weight model for coded entities.
 *
 * <p>Rigid designation (BARCAN-TAG-02): each tier constant carries its own fixed base weight
 * and hard ceiling, so the numbers cannot drift between call sites.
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
