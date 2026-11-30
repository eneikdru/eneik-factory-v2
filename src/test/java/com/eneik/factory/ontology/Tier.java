package com.eneik.factory.ontology;

/**
 * Entity trust tier. Ordinal order is the ranking order: T3 &gt; T2 &gt; T1.
 *
 * <p>The hard ceiling is a property of the tier, not of the entity: it is the
 * value that no runtime multiplier may ever push an effective weight past.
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
