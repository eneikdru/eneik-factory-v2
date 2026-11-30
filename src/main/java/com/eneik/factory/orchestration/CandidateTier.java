package com.eneik.factory.orchestration;

/**
 * Tier of a candidate work item, carrying the multiplier used by {@link EffectiveWeight}.
 */
public enum CandidateTier {
    T1(1.0),
    T2(2.5),
    T3(5.0);

    private final double multiplier;

    CandidateTier(double multiplier) {
        this.multiplier = multiplier;
    }

    public double getMultiplier() {
        return multiplier;
    }
}
