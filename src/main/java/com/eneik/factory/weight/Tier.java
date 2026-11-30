package com.eneik.factory.weight;

/**
 * Weight tiers with their base weights and hard ceilings.
 *
 * <p>T3 (base=5.0, max=8.0) &gt;&gt; T2 (base=2.5, max=4.0) &gt;&gt; T1 (base=1.0, hard ceiling max=1.5).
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
