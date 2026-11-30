package com.eneik.factory.weight;

/**
 * Weight tier with its rigid base weight and hard ceiling.
 *
 * <p>One identifier, one meaning across the system: T3 is the modern layer,
 * T2 the transitional layer, T1 the classical floor.
 */
public enum Tier {

    T3(5.0d, 8.0d),
    T2(2.5d, 4.0d),
    T1(1.0d, 1.5d);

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
