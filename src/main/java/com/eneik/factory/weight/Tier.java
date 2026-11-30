package com.eneik.factory.weight;

/**
 * Weight tiers with their base weight and hard ceiling.
 *
 * <p>Ordering invariant: T3 &gt; T2 &gt; T1 for equal multipliers.
 * T1 has a hard ceiling of 1.5 regardless of runtime multiplier.
 */
public enum Tier {
    T1(1.0d, 1.5d),
    T2(2.5d, 4.0d),
    T3(5.0d, 8.0d);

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
