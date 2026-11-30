package com.eneik.registry;

import java.util.Objects;

/** A registered entity carrying its tier and the weights derived from that tier. */
public final class RegistryEntity {

    private final String code;
    private final String tier;
    private final double baseWeight;
    private final double maxWeight;

    public RegistryEntity(String code, String tier, double baseWeight, double maxWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String code() {
        return code;
    }

    public String tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }

    /** Effective weight clamped to the tier maximum. */
    public double effectiveWeight(double runtimeMultiplier) {
        double raw = baseWeight * runtimeMultiplier;
        return Math.min(maxWeight, raw);
    }

    @Override
    public String toString() {
        return "RegistryEntity{" + code + ", tier=" + tier
                + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
