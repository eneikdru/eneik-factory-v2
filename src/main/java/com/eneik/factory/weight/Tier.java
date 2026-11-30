package com.eneik.factory.weight;

/**
 * Weight tiers with their declared base weight and hard ceiling.
 *
 * <p>Ordering invariant: T3 &gt; T2 &gt; T1 at equal runtime multipliers.
 * T1 has a hard ceiling of 1.5 that no runtime multiplier may exceed.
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
