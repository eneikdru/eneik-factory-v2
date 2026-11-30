package com.eneik.factory.weights;

/**
 * Weight tier with a fixed base weight and a hard ceiling.
 *
 * <p>The ceiling is an invariant of the tier: no multiplier, however large, may
 * push an effective weight above {@link #ceiling()}. T3 has decisive priority
 * over T2, which has priority over the classical floor T1.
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
