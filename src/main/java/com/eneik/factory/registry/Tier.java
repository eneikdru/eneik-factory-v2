package com.eneik.factory.registry;

/**
 * Three-tier weight model: T3 modern entities dominate T2 transitional layer,
 * which dominates the T1 classical floor.
 */
public enum Tier {
    T3(5.0, 8.0),
    T2(2.5, 4.0),
    T1(1.0, 1.5);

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
}
