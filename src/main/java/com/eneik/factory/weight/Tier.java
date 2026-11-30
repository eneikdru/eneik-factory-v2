package com.eneik.factory.weight;

/**
 * Weight tier with its base weight and hard ceiling.
 *
 * <p>Rigid designators (BARCAN-TAG-02):
 * <ul>
 *   <li>T3: base 5.0, max 8.0</li>
 *   <li>T2: base 2.5, max 4.0</li>
 *   <li>T1: base 1.0, max 1.5 (hard ceiling)</li>
 * </ul>
 */
public enum Tier {
    T3(5.0d, 8.0d),
    T2(2.5d, 4.0d),
    T1(1.0d, 1.5d);

    private final double baseWeight;
    private final double maxWeight;

    Tier(double baseWeight, double maxWeight) {
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }
}
