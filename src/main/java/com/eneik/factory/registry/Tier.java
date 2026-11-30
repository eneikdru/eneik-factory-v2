package com.eneik.factory.registry;

/**
 * Weight tier of a coded entity.
 *
 * <p>T3 (modern) has decisive priority over T2 (transitional) and T1 (classical
 * floor). The base weight and hard ceiling are fixed per tier so that ranking
 * cannot drift.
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

    /** Clamps a candidate weight into this tier's [baseWeight, ceiling] band. */
    public double clamp(double weight) {
        if (weight < baseWeight) {
            return baseWeight;
        }
        if (weight > ceiling) {
            return ceiling;
        }
        return weight;
    }
}
